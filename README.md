# GraminSetu

Rural Financial Inclusion & Microfinance Management web application built with HTML, CSS, JavaScript, and Java (`com.sun.net.httpserver.HttpServer`).

## Project Structure

- `backend/GraminSetuServer.java` - HTTP server, REST endpoints, authentication, and file persistence (`data/`).
- `frontend/login.html` - Login page for Admin, Credit Officer, and Cluster User accounts.
- `frontend/index.html` - Main dashboard, microloan origination, savings, repayments, and admin panel.
- `frontend/style.css` - Application styles and print rules.
- `frontend/app.js` - Frontend logic, charts, calculators, language toggle, and API calls.

## Running Locally

Compile and start the Java server from the project root:

```bash
javac backend/GraminSetuServer.java
java -cp backend GraminSetuServer
```

Open `http://localhost:8080/login.html` in a browser.

## Default Accounts

- Admin: `MGR-01` / `admin123`
- Credit Officer: `OFF-02` / `officer123`
- Cluster User: `SHG-GNT-204` / `user123`
