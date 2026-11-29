import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Student Management System - Java backend only.
 * Two features: Smart Lost & Found, and Student Budget Management.
 * Serves the HTML/CSS/JS files from ./public and exposes a JSON API under /api/.
 * No external libraries needed (uses the JDK's built-in HttpServer).
 */
public class Main {

    static final int PORT = 8080;
    static final Path PUBLIC_DIR = Paths.get("public").toAbsolutePath().normalize();
    static final Object LOCK = new Object();

    // ---------- In-memory data ----------
    static final List<Item> items = new ArrayList<>();
    static final List<Txn> txns = new ArrayList<>();
    static double monthlyLimit = 0;
    static int nextId = 1;

    static class Item {
        int id;
        String type;        // "lost" or "found"
        String name, category, description, location, contact, date;
        boolean resolved;
    }

    static class Txn {
        int id;
        String type;        // "income" or "expense"
        String title, category, date;
        double amount;
    }

    public static void main(String[] args) throws IOException {
        if (!load()) seedDemoData();
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/api/", Main::handleApi);
        server.createContext("/", Main::handleStatic);
        server.start();
        System.out.println("Student Management System running at http://localhost:" + PORT);
    }

    // ---------- Routing ----------
    static void handleApi(HttpExchange ex) throws IOException {
        int status = 200;
        String out;
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            Map<String, String> query = parseForm(ex.getRequestURI().getRawQuery());
            Map<String, String> body = parseForm(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            synchronized (LOCK) {
                if (path.equals("/api/items") && method.equals("GET")) {
                    out = itemsJson();
                } else if (path.equals("/api/items") && method.equals("POST")) {
                    out = addItem(body);
                } else if (path.equals("/api/items/resolve") && method.equals("POST")) {
                    out = resolveItem(intOf(query.get("id")));
                } else if (path.equals("/api/items") && method.equals("DELETE")) {
                    int id = intOf(query.get("id"));
                    items.removeIf(i -> i.id == id);
                    out = "{\"ok\":true}";
                } else if (path.equals("/api/budget") && method.equals("GET")) {
                    out = budgetJson();
                } else if (path.equals("/api/budget/limit") && method.equals("POST")) {
                    monthlyLimit = amountOf(body.get("amount"), true);
                    out = budgetJson();
                } else if (path.equals("/api/budget/transactions") && method.equals("POST")) {
                    addTxn(body);
                    out = budgetJson();
                } else if (path.equals("/api/budget/transactions") && method.equals("DELETE")) {
                    int id = intOf(query.get("id"));
                    txns.removeIf(t -> t.id == id);
                    out = budgetJson();
                } else {
                    status = 404;
                    out = error("Unknown API route");
                }
                if (!method.equals("GET") && status == 200) save();
            }
        } catch (IllegalArgumentException e) {
            status = 400;
            out = error(e.getMessage());
        } catch (Exception e) {
            status = 500;
            out = error("Server error");
            e.printStackTrace();
        }
        send(ex, status, "application/json; charset=utf-8", out.getBytes(StandardCharsets.UTF_8));
    }

    static void handleStatic(HttpExchange ex) throws IOException {
        String p = ex.getRequestURI().getPath();
        if (p.equals("/")) p = "/index.html";
        Path file = PUBLIC_DIR.resolve(p.substring(1)).normalize();
        if (!file.startsWith(PUBLIC_DIR) || !Files.isRegularFile(file)) {
            send(ex, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        send(ex, 200, contentType(file.toString()), Files.readAllBytes(file));
    }

    // ---------- Smart Lost & Found ----------
    static String addItem(Map<String, String> b) {
        Item it = new Item();
        it.type = required(b, "type").toLowerCase();
        if (!it.type.equals("lost") && !it.type.equals("found"))
            throw new IllegalArgumentException("Type must be lost or found");
        it.name = required(b, "name");
        it.category = required(b, "category");
        it.description = b.getOrDefault("description", "").trim();
        it.location = required(b, "location");
        it.contact = required(b, "contact");
        it.date = LocalDate.now().toString();
        it.id = nextId++;
        items.add(it);
        return "{\"id\":" + it.id + "}";
    }

    static String resolveItem(int id) {
        for (Item it : items) if (it.id == id) it.resolved = true;
        return "{\"ok\":true}";
    }

    /** Smart matching: a lost item is compared with found items (and vice versa). Score is 0-100. */
    static int score(Item a, Item b) {
        int s = 0;
        if (a.category.equalsIgnoreCase(b.category)) s += 30;

        Set<String> ta = tokens(a.name + " " + a.description);
        Set<String> tb = tokens(b.name + " " + b.description);
        if (!ta.isEmpty() && !tb.isEmpty()) {
            Set<String> common = new HashSet<>(ta);
            common.retainAll(tb);
            s += (int) Math.round(50.0 * common.size() / Math.min(ta.size(), tb.size()));
        }

        Set<String> la = tokens(a.location);
        la.retainAll(tokens(b.location));
        if (!la.isEmpty()) s += 20;

        return Math.min(s, 100);
    }

    static Set<String> tokens(String text) {
        Set<String> out = new HashSet<>();
        for (String w : text.toLowerCase().split("[^a-z0-9]+"))
            if (w.length() >= 3) out.add(w);
        return out;
    }

    static String itemsJson() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = items.size() - 1; i >= 0; i--) {
            Item it = items.get(i);
            if (sb.length() > 1) sb.append(',');
            sb.append(itemJson(it));
        }
        return sb.append(']').toString();
    }

    static String itemJson(Item it) {
        StringBuilder matches = new StringBuilder("[");
        if (!it.resolved) {
            List<Item> candidates = items.stream()
                    .filter(o -> !o.resolved && !o.type.equals(it.type) && score(it, o) >= 40)
                    .sorted((x, y) -> score(it, y) - score(it, x))
                    .limit(3).collect(Collectors.toList());
            for (Item o : candidates) {
                if (matches.length() > 1) matches.append(',');
                matches.append("{\"id\":").append(o.id)
                        .append(",\"name\":").append(str(o.name))
                        .append(",\"location\":").append(str(o.location))
                        .append(",\"contact\":").append(str(o.contact))
                        .append(",\"score\":").append(score(it, o)).append('}');
            }
        }
        matches.append(']');
        return "{\"id\":" + it.id + ",\"type\":" + str(it.type) + ",\"name\":" + str(it.name)
                + ",\"category\":" + str(it.category) + ",\"description\":" + str(it.description)
                + ",\"location\":" + str(it.location) + ",\"contact\":" + str(it.contact)
                + ",\"date\":" + str(it.date) + ",\"resolved\":" + it.resolved
                + ",\"matches\":" + matches + "}";
    }

    // ---------- Student Budget Management ----------
    static void addTxn(Map<String, String> b) {
        Txn t = new Txn();
        t.type = required(b, "type").toLowerCase();
        if (!t.type.equals("income") && !t.type.equals("expense"))
            throw new IllegalArgumentException("Type must be income or expense");
        t.title = required(b, "title");
        t.category = b.getOrDefault("category", "").trim();
        if (t.category.isEmpty()) t.category = t.type.equals("income") ? "Income" : "Other";
        t.amount = amountOf(b.get("amount"), false);
        t.date = b.getOrDefault("date", "").trim();
        if (t.date.isEmpty()) t.date = LocalDate.now().toString();
        t.id = nextId++;
        txns.add(t);
    }

    static String budgetJson() {
        double income = 0, spent = 0;
        Map<String, Double> byCategory = new TreeMap<>();
        for (Txn t : txns) {
            if (t.type.equals("income")) income += t.amount;
            else {
                spent += t.amount;
                byCategory.merge(t.category, t.amount, Double::sum);
            }
        }
        String status = "ok";
        if (monthlyLimit > 0 && spent > monthlyLimit) status = "over";
        else if (monthlyLimit > 0 && spent >= monthlyLimit * 0.8) status = "warning";

        StringBuilder cats = new StringBuilder("[");
        for (Map.Entry<String, Double> e : byCategory.entrySet()) {
            if (cats.length() > 1) cats.append(',');
            cats.append("{\"category\":").append(str(e.getKey())).append(",\"total\":").append(num(e.getValue())).append('}');
        }
        cats.append(']');

        StringBuilder list = new StringBuilder("[");
        for (int i = txns.size() - 1; i >= 0; i--) {
            Txn t = txns.get(i);
            if (list.length() > 1) list.append(',');
            list.append("{\"id\":").append(t.id).append(",\"type\":").append(str(t.type))
                    .append(",\"title\":").append(str(t.title)).append(",\"category\":").append(str(t.category))
                    .append(",\"date\":").append(str(t.date)).append(",\"amount\":").append(num(t.amount)).append('}');
        }
        list.append(']');

        return "{\"limit\":" + num(monthlyLimit) + ",\"income\":" + num(income) + ",\"spent\":" + num(spent)
                + ",\"balance\":" + num(income - spent) + ",\"status\":" + str(status)
                + ",\"byCategory\":" + cats + ",\"transactions\":" + list + "}";
    }

    // ---------- Helpers ----------
    static String required(Map<String, String> m, String key) {
        String v = m.get(key);
        if (v == null || v.trim().isEmpty()) throw new IllegalArgumentException("Please fill in: " + key);
        return v.trim();
    }

    static int intOf(String s) {
        try { return Integer.parseInt(s); }
        catch (Exception e) { throw new IllegalArgumentException("Invalid id"); }
    }

    static double amountOf(String s, boolean allowZero) {
        try {
            double d = Double.parseDouble(s.trim());
            if (d < 0 || (!allowZero && d == 0)) throw new NumberFormatException();
            return Math.round(d * 100.0) / 100.0;
        } catch (Exception e) {
            throw new IllegalArgumentException("Enter a valid amount");
        }
    }

    static Map<String, String> parseForm(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            String v = eq < 0 ? "" : pair.substring(eq + 1);
            map.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return map;
    }

    static String str(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    static String num(double d) { return String.format(Locale.US, "%.2f", d); }

    static String error(String msg) { return "{\"error\":" + str(msg) + "}"; }

    static String contentType(String name) {
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    static void send(HttpExchange ex, int status, String type, byte[] bytes) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    // ---------- Saving to disk (data/store.txt) so nothing is lost on restart ----------
    static final Path STORE = Paths.get("data", "store.txt");

    static String enc(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "");
    }

    static String dec(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
            } else sb.append(c);
        }
        return sb.toString();
    }

    static void save() {
        try {
            Files.createDirectories(STORE.getParent());
            List<String> lines = new ArrayList<>();
            lines.add("META\t" + nextId + "\t" + monthlyLimit);
            for (Item i : items)
                lines.add(String.join("\t", "ITEM", "" + i.id, i.type, enc(i.name), enc(i.category),
                        enc(i.description), enc(i.location), enc(i.contact), i.date, "" + i.resolved));
            for (Txn t : txns)
                lines.add(String.join("\t", "TXN", "" + t.id, t.type, enc(t.title), enc(t.category), t.date, "" + t.amount));
            Files.write(STORE, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("Could not save data: " + e.getMessage());
        }
    }

    static boolean load() {
        if (!Files.isRegularFile(STORE)) return false;
        try {
            for (String line : Files.readAllLines(STORE, StandardCharsets.UTF_8)) {
                String[] f = line.split("\t", -1);
                if (f[0].equals("META")) {
                    nextId = Integer.parseInt(f[1]);
                    monthlyLimit = Double.parseDouble(f[2]);
                } else if (f[0].equals("ITEM")) {
                    Item i = new Item();
                    i.id = Integer.parseInt(f[1]); i.type = f[2]; i.name = dec(f[3]); i.category = dec(f[4]);
                    i.description = dec(f[5]); i.location = dec(f[6]); i.contact = dec(f[7]);
                    i.date = f[8]; i.resolved = Boolean.parseBoolean(f[9]);
                    items.add(i);
                } else if (f[0].equals("TXN")) {
                    Txn t = new Txn();
                    t.id = Integer.parseInt(f[1]); t.type = f[2]; t.title = dec(f[3]); t.category = dec(f[4]);
                    t.date = f[5]; t.amount = Double.parseDouble(f[6]);
                    txns.add(t);
                }
            }
            return true;
        } catch (Exception e) {
            System.err.println("Could not read saved data, starting fresh: " + e.getMessage());
            items.clear(); txns.clear(); monthlyLimit = 0; nextId = 1;
            return false;
        }
    }

    static void seedDemoData() {
        String[][] seed = {
                {"lost", "Black leather wallet", "Wallet", "Has student ID and a blue card inside", "Library 2nd floor", "amira@campus.edu"},
                {"found", "Wallet black leather", "Wallet", "Found with a student ID card", "Library", "Security desk, Block A"},
                {"found", "Silver water bottle", "Bottle", "Dented near the cap", "Gym", "Reception"}
        };
        for (String[] s : seed) {
            Item it = new Item();
            it.type = s[0]; it.name = s[1]; it.category = s[2]; it.description = s[3];
            it.location = s[4]; it.contact = s[5]; it.date = LocalDate.now().toString(); it.id = nextId++;
            items.add(it);
        }
    }
}
