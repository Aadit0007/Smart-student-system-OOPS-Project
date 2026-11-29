// Front-end logic. All data lives in the Java backend; this file only calls /api/* and draws the results.
const CURRENCY = "$";

const $ = (sel) => document.querySelector(sel);
const esc = (t) =>
  String(t).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const money = (n) => CURRENCY + Number(n).toFixed(2);

async function api(path, method = "GET", data) {
  const opts = { method };
  if (data) {
    opts.headers = { "Content-Type": "application/x-www-form-urlencoded" };
    opts.body = new URLSearchParams(data).toString();
  }
  const res = await fetch("/api/" + path, opts);
  const json = await res.json();
  if (!res.ok) throw new Error(json.error || "Something went wrong");
  return json;
}

let toastTimer;
function toast(msg, isError = false) {
  const t = $("#toast");
  t.textContent = msg;
  t.className = "toast" + (isError ? " error" : "");
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (t.hidden = true), 3000);
}

// ---------- Tabs ----------
document.querySelectorAll(".tab").forEach((btn) =>
  btn.addEventListener("click", () => {
    document.querySelectorAll(".tab").forEach((b) => b.classList.toggle("active", b === btn));
    document.querySelectorAll(".panel").forEach((p) => (p.hidden = p.id !== btn.dataset.tab));
  })
);

// ---------- Lost & found ----------
let allItems = [];
let itemFilter = "all";

async function loadItems() {
  allItems = await api("items");
  renderItems();
}

function renderItems() {
  const shown = allItems.filter((i) =>
    itemFilter === "all" ? true : itemFilter === "open" ? !i.resolved : i.type === itemFilter
  );
  $("#items").innerHTML = shown.length
    ? shown.map(itemCard).join("")
    : '<p class="empty">Nothing here yet. Post a report to get started.</p>';
}

function itemCard(i) {
  const matches = i.matches.length
    ? `<div class="match"><strong>Possible ${i.type === "lost" ? "finds" : "owners"}</strong>${i.matches
        .map(
          (m) =>
            `${esc(m.name)} (${m.score}% match) at ${esc(m.location)}. Contact: ${esc(m.contact)}`
        )
        .join("<br>")}</div>`
    : "";
  return `
    <article class="tag ${i.type} ${i.resolved ? "resolved" : ""}">
      <div class="tag-head">
        <span class="badge">${i.type === "lost" ? "Lost" : "Found"}</span>
        <h3>${esc(i.name)}</h3>
        <span class="muted">${esc(i.category)}</span>
      </div>
      ${i.description ? `<p>${esc(i.description)}</p>` : ""}
      <p class="muted">${esc(i.location)} · ${esc(i.date)} · ${esc(i.contact)}</p>
      ${matches}
      <div class="actions">
        ${i.resolved ? '<span class="muted">Returned to owner</span>' : `<button class="btn small" data-resolve="${i.id}">Mark as returned</button>`}
        <button class="btn small ghost" data-delete-item="${i.id}">Delete</button>
      </div>
    </article>`;
}

$("#item-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    await api("items", "POST", Object.fromEntries(new FormData(e.target)));
    e.target.reset();
    toast("Report posted");
    loadItems();
  } catch (err) {
    toast(err.message, true);
  }
});

$("#item-filters").addEventListener("click", (e) => {
  if (!e.target.dataset.filter) return;
  itemFilter = e.target.dataset.filter;
  document.querySelectorAll("#item-filters .chip").forEach((c) => c.classList.toggle("active", c === e.target));
  renderItems();
});

$("#items").addEventListener("click", async (e) => {
  try {
    if (e.target.dataset.resolve) {
      await api("items/resolve?id=" + e.target.dataset.resolve, "POST");
      toast("Marked as returned");
    } else if (e.target.dataset.deleteItem) {
      await api("items?id=" + e.target.dataset.deleteItem, "DELETE");
      toast("Report deleted");
    } else return;
    loadItems();
  } catch (err) {
    toast(err.message, true);
  }
});

// ---------- Budget ----------
function renderBudget(b) {
  $("#s-income").textContent = money(b.income);
  $("#s-spent").textContent = money(b.spent);
  $("#s-balance").textContent = money(b.balance);
  $("#s-balance").classList.toggle("neg", b.balance < 0);

  const fill = $("#meter-fill");
  const text = $("#limit-text");
  fill.className = b.status === "ok" ? "" : b.status;
  text.className = "muted" + (b.status === "over" ? " over" : "");
  if (b.limit > 0) {
    fill.style.width = Math.min(100, (b.spent / b.limit) * 100) + "%";
    const left = b.limit - b.spent;
    text.textContent =
      b.status === "over"
        ? `You are ${money(-left)} over your ${money(b.limit)} limit.`
        : `${money(left)} left of your ${money(b.limit)} limit.` +
          (b.status === "warning" ? " You have used over 80%." : "");
  } else {
    fill.style.width = "0";
    text.textContent = "No limit set yet.";
  }

  const max = Math.max(...b.byCategory.map((c) => c.total), 1);
  $("#categories").innerHTML = b.byCategory.length
    ? b.byCategory
        .map(
          (c) => `<div class="cat-row"><div class="line"><span>${esc(c.category)}</span><span>${money(c.total)}</span></div>
          <div class="track"><div class="fill" style="width:${(c.total / max) * 100}%"></div></div></div>`
        )
        .join("")
    : '<p class="empty">No expenses yet.</p>';

  $("#txns").innerHTML = b.transactions.length
    ? b.transactions
        .map(
          (t) => `<div class="txn"><div>${esc(t.title)}<small>${esc(t.category)} · ${esc(t.date)}</small></div>
          <span class="amt ${t.type}">${t.type === "income" ? "+" : "-"}${money(t.amount)}</span>
          <button class="btn small ghost" data-delete-txn="${t.id}">Delete</button></div>`
        )
        .join("")
    : '<p class="empty">No transactions yet. Add your first one.</p>';
}

async function loadBudget() {
  renderBudget(await api("budget"));
}

$("#limit-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    renderBudget(await api("budget/limit", "POST", Object.fromEntries(new FormData(e.target))));
    toast("Limit saved");
  } catch (err) {
    toast(err.message, true);
  }
});

$("#txn-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    renderBudget(await api("budget/transactions", "POST", Object.fromEntries(new FormData(e.target))));
    e.target.reset();
    toast("Transaction added");
  } catch (err) {
    toast(err.message, true);
  }
});

$("#txns").addEventListener("click", async (e) => {
  if (!e.target.dataset.deleteTxn) return;
  try {
    renderBudget(await api("budget/transactions?id=" + e.target.dataset.deleteTxn, "DELETE"));
  } catch (err) {
    toast(err.message, true);
  }
});

loadItems();
loadBudget();
