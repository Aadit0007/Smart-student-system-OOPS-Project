# STUDENT DESK - Student Management System

Student Desk is a simple web-based student management system built using Java for the backend and HTML, CSS, and JavaScript for the frontend. The project focuses on solving common student problems through two main modules: a Smart Lost & Found system and a Student Budget Manager.

---

## Features

### 1. Smart Lost & Found

Students can report items they have lost or found around campus.

Features include:
- Create Lost or Found reports
- Enter item details, category, location, and contact information
- Automatic matching between lost and found items
- View potential matches directly on each report
- Mark an item as returned once it has been recovered
- Delete reports when no longer needed

#### How Matching Works
The system calculates a similarity score between lost and found items using:
- Item category
- Matching keywords in item names and descriptions
- Matching keywords in locations

Each match receives a score from **0 to 100**.

If the score is **40 or higher**, the system displays the potential match together with the other student's contact information.

---

### 2. Student Budget Manager

A simple budgeting tool that helps students track their income and expenses.

Features include:
- Add income transactions
- Add expense transactions
- Set a monthly spending limit
- Track current balance
- View spending by category
- Delete transactions when required

#### Spending Alerts
- Warning notification when spending reaches **80%** of the monthly limit
- Red alert when spending exceeds the limit

---

## Technologies Used

### Backend
- Java 17+
- Built-in Java HTTP Server
- File-based data storage

### Frontend
- HTML
- CSS
- JavaScript

No external libraries or frameworks are required.

---

## Project Structure
