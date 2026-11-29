#!/bin/sh
cd "$(dirname "$0")" || exit 1
javac Main.java || { echo "Install a JDK (version 17 or newer) and try again."; exit 1; }
echo "Starting server at http://localhost:8080 (Ctrl+C to stop)"
java Main
