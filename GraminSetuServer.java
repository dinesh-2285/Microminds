import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Main HTTP server and REST API for GraminSetu
public class GraminSetuServer {

    private static final int PORT = 8080;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Path DATA_DIR = Paths.get("data");

    private static final List<Cluster> clusters = new ArrayList<>();
    private static final List<Loan> loans = new ArrayList<>();
    private static final List<LedgerEntry> ledger = new ArrayList<>();
    private static final List<UserAccount> accounts = new ArrayList<>();
    private static final List<AuditLog> auditLogs = new ArrayList<>();
    private static final Map<String, SessionInfo> sessions = new ConcurrentHashMap<>();

    // lending policy defaults
    private static double policySavingsMultiplier = 4.0;
    private static double policyBaseInterestRate = 12.0;
    private static double policyMaxLoanLimit = 250000.0;

    private static int loanSeq = 1006;
    private static int txnSeq = 5006;
    private static int auditSeq = 9001;

    

    static class Cluster {
        String id, district, sector, accountMasked, status;
        int members;
        double savingsBalance;

        Cluster(String id, String district, String sector, String accountMasked, int members, double savingsBalance, String status) {
            this.id = id;
            this.district = district;
            this.sector = sector;
            this.accountMasked = accountMasked;
            this.members = members;
            this.savingsBalance = savingsBalance;
            this.status = status;
        }
    }

    static class Loan {
        String id, clusterId, sector, frequency, status, createdAt;
        double amount, outstanding, interestRate, emi;
        int tenureMonths, overdueDays;

        Loan(String id, String clusterId, String sector, double amount, double outstanding,
             int tenureMonths, double interestRate, String frequency, double emi, String status, String createdAt, int overdueDays) {
            this.id = id;
            this.clusterId = clusterId;
            this.sector = sector;
            this.amount = amount;
            this.outstanding = outstanding;
            this.tenureMonths = tenureMonths;
            this.interestRate = interestRate;
            this.frequency = frequency;
            this.emi = emi;
            this.status = status;
            this.createdAt = createdAt;
            this.overdueDays = overdueDays;
        }
    }

    static class LedgerEntry {
        String id, receiptNo, timestamp, clusterId, type, status, notes;
        double amount;

        LedgerEntry(String id, String receiptNo, String timestamp, String clusterId,
                    String type, double amount, String status, String notes) {
            this.id = id;
            this.receiptNo = receiptNo;
            this.timestamp = timestamp;
            this.clusterId = clusterId;
            this.type = type;
            this.amount = amount;
            this.status = status;
            this.notes = notes;
        }
    }

    static class UserAccount {
        String staffId, passwordHash, role, branchCode, status, clusterId;

        UserAccount(String staffId, String passwordHash, String role, String branchCode, String status, String clusterId) {
            this.staffId = staffId;
            this.passwordHash = passwordHash;
            this.role = role;
            this.branchCode = branchCode;
            this.status = status;
            this.clusterId = clusterId == null ? "" : clusterId;
        }
    }

    static class AuditLog {
        String id, timestamp, staffId, role, action, details;

        AuditLog(String id, String timestamp, String staffId, String role, String action, String details) {
            this.id = id;
            this.timestamp = timestamp;
            this.staffId = staffId;
            this.role = role;
            this.action = action;
            this.details = details;
        }
    }

    static class SessionInfo {
        String token, staffId, role, branchCode, clusterId;

        SessionInfo(String token, String staffId, String role, String branchCode, String clusterId) {
            this.token = token;
            this.staffId = staffId;
            this.role = role;
            this.branchCode = branchCode;
            this.clusterId = clusterId == null ? "" : clusterId;
        }
    }

    public static void main(String[] args) throws IOException {
        loadOrSeedData();

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        // Static Frontend Files
        server.createContext("/", GraminSetuServer::handleStaticFiles);

        // Public Auth & Health Endpoints
        server.createContext("/api/health", GraminSetuServer::handleHealth);
        server.createContext("/api/login", GraminSetuServer::handleLogin);
        server.createContext("/api/logout", GraminSetuServer::handleLogout);
        server.createContext("/api/me", GraminSetuServer::handleMe);
        server.createContext("/api/change-password", GraminSetuServer::handleChangePassword);

        // Core Operations Endpoints (Role-Scoped)
        server.createContext("/api/dashboard", GraminSetuServer::handleDashboard);
        server.createContext("/api/loans/approve", GraminSetuServer::handleApproveLoan);
        server.createContext("/api/loans/reject", GraminSetuServer::handleRejectLoan);
        server.createContext("/api/loans", GraminSetuServer::handleCreateLoan);
        server.createContext("/api/savings", GraminSetuServer::handleSavings);
        server.createContext("/api/repayments", GraminSetuServer::handleRepayments);

        // Admin Governance Endpoints (Admin Role Only)
        server.createContext("/api/admin/clusters/status", GraminSetuServer::handleClusterStatus);
        server.createContext("/api/admin/clusters", GraminSetuServer::handleAdminClusters);
        server.createContext("/api/admin/policy", GraminSetuServer::handleAdminPolicy);
        server.createContext("/api/admin/staff/status", GraminSetuServer::handleStaffStatus);
        server.createContext("/api/admin/staff", GraminSetuServer::handleAdminStaff);
        server.createContext("/api/admin/loans/overdue", GraminSetuServer::handleToggleOverdue);
        server.createContext("/api/admin/export", GraminSetuServer::handleAdminExport);
        server.createContext("/api/admin/reset", GraminSetuServer::handleAdminReset);

        server.setExecutor(null);
        server.start();

        System.out.println("GraminSetu server running at http://localhost:" + PORT + "/login.html");
        System.out.println("Data folder: " + DATA_DIR.toAbsolutePath());
    }
    // SHA-256 Hashing Helper

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                String h = Integer.toHexString(0xff & b);
                if (h.length() == 1) hex.append('0');
                hex.append(h);
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 unavailable", e);
        }
    }
    // File-Based Persistence (./data/*.dat)

    private static synchronized void loadOrSeedData() {
        try {
            if (!Files.exists(DATA_DIR)) Files.createDirectories(DATA_DIR);
            Path clustersFile = DATA_DIR.resolve("clusters.dat");
            if (Files.exists(clustersFile)) {
                loadAllFromDisk();
                System.out.println("Loaded existing records from " + DATA_DIR.toAbsolutePath());
            } else {
                seedInitialData();
                saveAllToDisk();
                System.out.println("Seeded initial records and saved to " + DATA_DIR.toAbsolutePath());
            }
        } catch (Exception e) {
            System.err.println("Warning: Falling back to in-memory seed: " + e.getMessage());
            seedInitialData();
        }
    }

    private static void seedInitialData() {
        clusters.clear(); loans.clear(); ledger.clear(); accounts.clear(); auditLogs.clear();
        policySavingsMultiplier = 4.0;
        policyBaseInterestRate = 12.0;
        policyMaxLoanLimit = 250000.0;
        loanSeq = 1006; txnSeq = 5006; auditSeq = 9001;

        // default accounts
        accounts.add(new UserAccount("MGR-01", sha256("admin123"), "ADMIN", "BR-GNT-01", "Active", ""));
        accounts.add(new UserAccount("OFF-02", sha256("officer123"), "OFFICER", "BR-VJA-02", "Active", ""));
        accounts.add(new UserAccount("OFF-03", sha256("officer123"), "OFFICER", "BR-KRN-03", "Active", ""));
        accounts.add(new UserAccount("SHG-GNT-204", sha256("user123"), "USER", "CL-GNT", "Active", "SHG-GNT-204"));
        accounts.add(new UserAccount("JLG-VJA-118", sha256("user123"), "USER", "CL-VJA", "Active", "JLG-VJA-118"));

        clusters.add(new Cluster("SHG-GNT-204", "Guntur", "Agriculture", "ACC-****-4821", 12, 42000, "Active"));
        clusters.add(new Cluster("JLG-VJA-118", "Krishna", "Dairy & Livestock", "ACC-****-7390", 8, 28500, "Active"));
        clusters.add(new Cluster("CL-KRN-309", "Kurnool", "Handloom & Crafts", "ACC-****-1954", 15, 51000, "Active"));
        clusters.add(new Cluster("SHG-NLR-412", "Nellore", "Rural Retail", "ACC-****-6208", 10, 34000, "Active"));
        clusters.add(new Cluster("JLG-WGD-515", "West Godavari", "Agriculture", "ACC-****-9142", 9, 36500, "Active"));

        loans.add(new Loan("LN-1001", "SHG-GNT-204", "Agriculture", 80000, 48000, 12, 12.0, "Monthly", 7108, "Active", "2026-08-14 10:15", 0));
        loans.add(new Loan("LN-1002", "JLG-VJA-118", "Dairy & Livestock", 96000, 82500, 12, 11.5, "Monthly", 8510, "Active", "2026-09-02 14:30", 0));
        loans.add(new Loan("LN-1003", "CL-KRN-309", "Handloom & Crafts", 120000, 120000, 18, 12.0, "Monthly", 7318, "Pending", "2026-12-09 11:05", 0));
        loans.add(new Loan("LN-1004", "SHG-NLR-412", "Rural Retail", 60000, 0, 12, 12.0, "Monthly", 5331, "Closed", "2026-01-20 09:40", 0));
        loans.add(new Loan("LN-1005", "JLG-WGD-515", "Agriculture", 95000, 95000, 12, 12.0, "Seasonal", 8441, "Pending", "2026-12-10 16:20", 0));

        ledger.add(new LedgerEntry("TXN-5005", "RCP-8805", "2026-12-10 16:20", "JLG-WGD-515", "LOAN_APPLICATION", 95000, "Pending", "Seasonal agri-input loan submitted for underwriting"));
        ledger.add(new LedgerEntry("TXN-5004", "RCP-8804", "2026-12-10 09:30", "SHG-NLR-412", "REPAYMENT", 5331, "Verified", "Final settlement - LN-1004 closed"));
        ledger.add(new LedgerEntry("TXN-5003", "RCP-8803", "2026-12-09 11:05", "CL-KRN-309", "LOAN_APPLICATION", 120000, "Pending", "Handloom working capital (4x corpus verified)"));
        ledger.add(new LedgerEntry("TXN-5002", "RCP-8802", "2026-12-08 15:45", "JLG-VJA-118", "SAVINGS_DEPOSIT", 4500, "Verified", "Monthly SHG corpus contribution"));
        ledger.add(new LedgerEntry("TXN-5001", "RCP-8801", "2026-12-08 10:20", "SHG-GNT-204", "REPAYMENT", 7108, "Verified", "Installment collected for LN-1001"));

        auditLogs.add(new AuditLog("AUD-9000", "2026-12-10 09:00", "MGR-01", "ADMIN", "SYSTEM_INIT", "Initial system setup complete"));
    }

    private static synchronized void saveAllToDisk() {
        try {
            if (!Files.exists(DATA_DIR)) Files.createDirectories(DATA_DIR);

            Properties props = new Properties();
            props.setProperty("savingsMultiplier", String.valueOf(policySavingsMultiplier));
            props.setProperty("baseInterestRate", String.valueOf(policyBaseInterestRate));
            props.setProperty("maxLoanLimit", String.valueOf(policyMaxLoanLimit));
            props.setProperty("loanSeq", String.valueOf(loanSeq));
            props.setProperty("txnSeq", String.valueOf(txnSeq));
            props.setProperty("auditSeq", String.valueOf(auditSeq));
            try (OutputStream out = Files.newOutputStream(DATA_DIR.resolve("policy.properties"))) {
                props.store(out, "GraminSetu config");
            }

            List<String> cLines = new ArrayList<>();
            for (Cluster c : clusters) {
                cLines.add(joinPipe(c.id, c.district, c.sector, c.accountMasked, String.valueOf(c.members), String.valueOf(c.savingsBalance), c.status));
            }
            Files.write(DATA_DIR.resolve("clusters.dat"), cLines, StandardCharsets.UTF_8);

            List<String> lLines = new ArrayList<>();
            for (Loan l : loans) {
                lLines.add(joinPipe(l.id, l.clusterId, l.sector, String.valueOf(l.amount), String.valueOf(l.outstanding),
                        String.valueOf(l.tenureMonths), String.valueOf(l.interestRate), l.frequency, String.valueOf(l.emi), l.status, l.createdAt, String.valueOf(l.overdueDays)));
            }
            Files.write(DATA_DIR.resolve("loans.dat"), lLines, StandardCharsets.UTF_8);

            List<String> tLines = new ArrayList<>();
            for (LedgerEntry t : ledger) {
                tLines.add(joinPipe(t.id, t.receiptNo, t.timestamp, t.clusterId, t.type, String.valueOf(t.amount), t.status, t.notes));
            }
            Files.write(DATA_DIR.resolve("ledger.dat"), tLines, StandardCharsets.UTF_8);

            List<String> sLines = new ArrayList<>();
            for (UserAccount s : accounts) {
                sLines.add(joinPipe(s.staffId, s.passwordHash, s.role, s.branchCode, s.status, s.clusterId));
            }
            Files.write(DATA_DIR.resolve("staff.dat"), sLines, StandardCharsets.UTF_8);

            List<String> aLines = new ArrayList<>();
            for (AuditLog a : auditLogs) {
                aLines.add(joinPipe(a.id, a.timestamp, a.staffId, a.role, a.action, a.details));
            }
            Files.write(DATA_DIR.resolve("audit.dat"), aLines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("Error: Failed to save data: " + e.getMessage());
        }
    }

    private static void loadAllFromDisk() throws IOException {
        Path pFile = DATA_DIR.resolve("policy.properties");
        if (Files.exists(pFile)) {
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(pFile)) { props.load(in); }
            policySavingsMultiplier = Double.parseDouble(props.getProperty("savingsMultiplier", "4.0"));
            policyBaseInterestRate = Double.parseDouble(props.getProperty("baseInterestRate", "12.0"));
            policyMaxLoanLimit = Double.parseDouble(props.getProperty("maxLoanLimit", "250000.0"));
            loanSeq = Integer.parseInt(props.getProperty("loanSeq", "1006"));
            txnSeq = Integer.parseInt(props.getProperty("txnSeq", "5006"));
            auditSeq = Integer.parseInt(props.getProperty("auditSeq", "9001"));
        }

        clusters.clear();
        for (String line : Files.readAllLines(DATA_DIR.resolve("clusters.dat"), StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\\|", -1);
            if (p.length >= 7) {
                clusters.add(new Cluster(p[0], p[1], p[2], p[3], Integer.parseInt(p[4]), Double.parseDouble(p[5]), p[6]));
            }
        }

        loans.clear();
        if (Files.exists(DATA_DIR.resolve("loans.dat"))) {
            for (String line : Files.readAllLines(DATA_DIR.resolve("loans.dat"), StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\|", -1);
                if (p.length >= 11) {
                    int overdue = p.length >= 12 ? Integer.parseInt(p[11]) : 0;
                    loans.add(new Loan(p[0], p[1], p[2], Double.parseDouble(p[3]), Double.parseDouble(p[4]),
                            Integer.parseInt(p[5]), Double.parseDouble(p[6]), p[7], Double.parseDouble(p[8]), p[9], p[10], overdue));
                }
            }
        }

        ledger.clear();
        if (Files.exists(DATA_DIR.resolve("ledger.dat"))) {
            for (String line : Files.readAllLines(DATA_DIR.resolve("ledger.dat"), StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\|", -1);
                if (p.length >= 8) {
                    ledger.add(new LedgerEntry(p[0], p[1], p[2], p[3], p[4], Double.parseDouble(p[5]), p[6], p[7]));
                }
            }
        }

        accounts.clear();
        if (Files.exists(DATA_DIR.resolve("staff.dat"))) {
            for (String line : Files.readAllLines(DATA_DIR.resolve("staff.dat"), StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\|", -1);
                if (p.length >= 5) {
                    String storedPwd = p[1].length() == 64 ? p[1] : sha256(p[1]);
                    String cid = p.length >= 6 ? p[5] : ("USER".equalsIgnoreCase(p[2]) ? p[0] : "");
                    accounts.add(new UserAccount(p[0], storedPwd, p[2], p[3], p[4], cid));
                }
            }
        }
        // Ensure default demo Cluster User exists if upgrading from v3 data
        if (findAccount("SHG-GNT-204") == null) {
            accounts.add(new UserAccount("SHG-GNT-204", sha256("user123"), "USER", "CL-GNT", "Active", "SHG-GNT-204"));
        }

        auditLogs.clear();
        if (Files.exists(DATA_DIR.resolve("audit.dat"))) {
            for (String line : Files.readAllLines(DATA_DIR.resolve("audit.dat"), StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\|", -1);
                if (p.length >= 6) {
                    auditLogs.add(new AuditLog(p[0], p[1], p[2], p[3], p[4], p[5]));
                }
            }
        }
    }

    private static String joinPipe(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append("|");
            sb.append(parts[i] == null ? "" : parts[i].replace("|", "/").replace("\n", " ").replace("\r", ""));
        }
        return sb.toString();
    }
    // Static Frontend File Serving

    private static void handleStaticFiles(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        String rawPath = ex.getRequestURI().getPath();
        if (rawPath == null || "/".equals(rawPath)) rawPath = "/login.html";

        String safeFile = rawPath.replace("..", "").replaceFirst("^/", "");
        Path filePath = resolveFrontendFile(safeFile);

        if (filePath == null || !Files.exists(filePath) || Files.isDirectory(filePath)) {
            sendText(ex, 404, "File not found: " + safeFile);
            return;
        }

        byte[] content = Files.readAllBytes(filePath);
        ex.getResponseHeaders().set("Content-Type", getMimeType(safeFile));
        ex.sendResponseHeaders(200, content.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(content); }
    }

    private static Path resolveFrontendFile(String fileName) {
        Path p1 = Paths.get("frontend", fileName);
        if (Files.exists(p1)) return p1;
        Path p2 = Paths.get("..", "frontend", fileName);
        if (Files.exists(p2)) return p2;
        Path p3 = Paths.get(fileName);
        if (Files.exists(p3)) return p3;
        return null;
    }

    private static String getMimeType(String fileName) {
        if (fileName.endsWith(".html")) return "text/html; charset=UTF-8";
        if (fileName.endsWith(".css")) return "text/css; charset=UTF-8";
        if (fileName.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (fileName.endsWith(".json")) return "application/json; charset=UTF-8";
        if (fileName.endsWith(".svg")) return "image/svg+xml";
        if (fileName.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }
    // Authentication & Role Guards

    private static void handleHealth(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        sendJson(ex, 200, "{\"status\":\"UP\",\"service\":\"GraminSetu API\",\"rbac\":\"3-Tier\"}");
    }

    private static synchronized void handleLogin(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String body = readBody(ex);
        String staffId = extractString(body, "staffId").toUpperCase();
        String password = extractString(body, "password");

        UserAccount found = findAccount(staffId);
        if (found == null || !found.passwordHash.equals(sha256(password))) {
            sendJson(ex, 401, "{\"error\":\"Invalid ID or Password\"}");
            return;
        }
        if (!"Active".equalsIgnoreCase(found.status)) {
            sendJson(ex, 403, "{\"error\":\"This account has been disabled by Admin\"}");
            return;
        }

        String token = UUID.randomUUID().toString();
        SessionInfo session = new SessionInfo(token, found.staffId, found.role, found.branchCode, found.clusterId);
        sessions.put(token, session);

        addAudit(found.staffId, found.role, "PORTAL_LOGIN", "Authenticated session opened (" + found.branchCode + ")");
        saveAllToDisk();

        sendJson(ex, 200, "{\"token\":\"" + esc(token) + "\",\"user\":{"
                + "\"staffId\":\"" + esc(found.staffId) + "\","
                + "\"role\":\"" + esc(found.role) + "\","
                + "\"branchCode\":\"" + esc(found.branchCode) + "\","
                + "\"clusterId\":\"" + esc(found.clusterId) + "\""
                + "}}");
    }

    private static synchronized void handleLogout(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        String token = extractToken(ex);
        if (token != null) {
            SessionInfo s = sessions.remove(token);
            if (s != null) {
                addAudit(s.staffId, s.role, "PORTAL_LOGOUT", "Session terminated cleanly");
                saveAllToDisk();
            }
        }
        sendJson(ex, 200, "{\"message\":\"Logged out\"}");
    }

    private static void handleMe(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAuth(ex);
        if (s == null) return;
        sendJson(ex, 200, "{\"staffId\":\"" + esc(s.staffId) + "\",\"role\":\"" + esc(s.role) + "\",\"branchCode\":\"" + esc(s.branchCode) + "\",\"clusterId\":\"" + esc(s.clusterId) + "\"}");
    }

    private static synchronized void handleChangePassword(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAuth(ex);
        if (s == null) return;

        String body = readBody(ex);
        String currentPwd = extractString(body, "currentPassword");
        String newPwd = extractString(body, "newPassword");

        if (newPwd.length() < 4) {
            sendJson(ex, 400, "{\"error\":\"New password must be at least 4 characters\"}");
            return;
        }
        UserAccount acc = findAccount(s.staffId);
        if (acc == null || !acc.passwordHash.equals(sha256(currentPwd))) {
            sendJson(ex, 400, "{\"error\":\"Current password is incorrect\"}");
            return;
        }

        acc.passwordHash = sha256(newPwd);
        addAudit(s.staffId, s.role, "PASSWORD_CHANGED", "Updated account password (SHA-256 rotated)");
        saveAllToDisk();
        sendJson(ex, 200, "{\"message\":\"Password updated securely\"}");
    }

    private static SessionInfo requireAuth(HttpExchange ex) throws IOException {
        String token = extractToken(ex);
        SessionInfo s = token != null ? sessions.get(token) : null;
        if (s == null) {
            sendJson(ex, 401, "{\"error\":\"Unauthorized - please sign in\"}");
            return null;
        }
        return s;
    }

    private static SessionInfo requireStaff(HttpExchange ex) throws IOException {
        SessionInfo s = requireAuth(ex);
        if (s == null) return null;
        if (!"ADMIN".equalsIgnoreCase(s.role) && !"OFFICER".equalsIgnoreCase(s.role)) {
            sendJson(ex, 403, "{\"error\":\"Forbidden - Staff (Admin/Officer) privileges required\"}");
            return null;
        }
        return s;
    }

    private static SessionInfo requireAdmin(HttpExchange ex) throws IOException {
        SessionInfo s = requireAuth(ex);
        if (s == null) return null;
        if (!"ADMIN".equalsIgnoreCase(s.role)) {
            sendJson(ex, 403, "{\"error\":\"Forbidden - Admin privileges required\"}");
            return null;
        }
        return s;
    }

    private static String extractToken(HttpExchange ex) {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) return auth.substring(7).trim();
        return ex.getRequestHeaders().getFirst("X-Auth-Token");
    }
    // Core Operations Endpoints (Role-Scoped)

    private static synchronized void handleDashboard(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAuth(ex);
        if (s == null) return;
        sendJson(ex, 200, buildDashboardJson(s));
    }

    private static synchronized void handleCreateLoan(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAuth(ex);
        if (s == null) return;
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String body = readBody(ex);
        // restrict cluster users to their own cluster
        String clusterId = "USER".equalsIgnoreCase(s.role) ? s.clusterId : extractString(body, "clusterId");
        String sector = extractString(body, "sector");
        String frequency = extractString(body, "frequency");
        double amount = extractDouble(body, "amount", 0);
        int tenure = (int) extractDouble(body, "tenureMonths", 12);
        double rate = "USER".equalsIgnoreCase(s.role) ? policyBaseInterestRate : extractDouble(body, "interestRate", policyBaseInterestRate);

        Cluster cluster = findCluster(clusterId);
        if (cluster == null || !"Active".equalsIgnoreCase(cluster.status)) {
            sendJson(ex, 400, "{\"error\":\"Selected cluster is invalid or inactive\"}");
            return;
        }

        double maxBySavings = cluster.savingsBalance * policySavingsMultiplier;
        double effectiveMax = Math.min(maxBySavings, policyMaxLoanLimit);
        if (amount <= 0 || amount > effectiveMax) {
            sendJson(ex, 400, "{\"error\":\"Amount exceeds policy limit (Max Rs. " + Math.round(effectiveMax) + ")\"}");
            return;
        }

        if (sector.isEmpty()) sector = cluster.sector;
        if (frequency.isEmpty()) frequency = "Monthly";
        if (tenure < 3) tenure = 3;

        double monthlyRate = (rate / 100.0) / 12.0;
        double emi = (monthlyRate == 0)
                ? (amount / tenure)
                : (amount * monthlyRate * Math.pow(1 + monthlyRate, tenure)) / (Math.pow(1 + monthlyRate, tenure) - 1);

        String id = "LN-" + (loanSeq++);
        String now = LocalDateTime.now().format(TIME_FMT);
        Loan loan = new Loan(id, clusterId, sector, amount, amount, tenure, rate, frequency, Math.round(emi), "Pending", now, 0);
        loans.add(0, loan);

        String originTag = "USER".equalsIgnoreCase(s.role) ? "Self-service request by " + s.staffId : "Originated by " + s.staffId;
        addLedger(clusterId, "LOAN_APPLICATION", amount, "Pending", originTag + " (" + id + ", " + tenure + "m)");
        addAudit(s.staffId, s.role, "LOAN_ORIGINATED", "Submitted " + id + " for " + clusterId + " (Rs. " + Math.round(amount) + ")");
        saveAllToDisk();

        sendJson(ex, 201, "{\"message\":\"Loan submitted for underwriting\",\"loanId\":\"" + id + "\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleApproveLoan(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String loanId = extractString(body, "loanId");
        if (loanId.isEmpty()) loanId = extractString(body, "id");

        Loan loan = findLoan(loanId);
        if (loan == null || !"Pending".equalsIgnoreCase(loan.status)) {
            sendJson(ex, 400, "{\"error\":\"Pending loan not found\"}");
            return;
        }

        loan.status = "Active";
        addLedger(loan.clusterId, "LOAN_DISBURSEMENT", loan.amount, "Verified", "Approved & disbursed " + loan.id + " by " + s.staffId);
        addAudit(s.staffId, s.role, "LOAN_APPROVED", "Approved & disbursed " + loan.id + " (" + loan.clusterId + ")");
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Loan approved & disbursed\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleRejectLoan(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String loanId = extractString(body, "loanId");
        if (loanId.isEmpty()) loanId = extractString(body, "id");

        Loan loan = findLoan(loanId);
        if (loan == null || !"Pending".equalsIgnoreCase(loan.status)) {
            sendJson(ex, 400, "{\"error\":\"Pending loan not found\"}");
            return;
        }

        loan.status = "Rejected";
        loan.outstanding = 0;
        addLedger(loan.clusterId, "LOAN_REJECTED", loan.amount, "Rejected", "Underwriting declined " + loan.id + " by " + s.staffId);
        addAudit(s.staffId, s.role, "LOAN_REJECTED", "Declined " + loan.id + " (" + loan.clusterId + ")");
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Loan rejected\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleSavings(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireStaff(ex);
        if (s == null) return;

        String body = readBody(ex);
        String clusterId = extractString(body, "clusterId");
        String type = extractString(body, "type").toUpperCase();
        double amount = extractDouble(body, "amount", 0);

        Cluster cluster = findCluster(clusterId);
        if (cluster == null || !"Active".equalsIgnoreCase(cluster.status) || amount <= 0) {
            sendJson(ex, 400, "{\"error\":\"Invalid/inactive cluster or transaction amount\"}");
            return;
        }

        LedgerEntry entry;
        if (type.contains("WITHDRAW")) {
            if (amount > cluster.savingsBalance) {
                sendJson(ex, 400, "{\"error\":\"Insufficient cluster savings balance\"}");
                return;
            }
            cluster.savingsBalance -= amount;
            entry = addLedger(clusterId, "SAVINGS_WITHDRAWAL", amount, "Verified", "Corpus withdrawal posted by " + s.staffId);
            addAudit(s.staffId, s.role, "SAVINGS_WITHDRAWAL", clusterId + " withdrew Rs. " + Math.round(amount));
        } else {
            cluster.savingsBalance += amount;
            entry = addLedger(clusterId, "SAVINGS_DEPOSIT", amount, "Verified", "Corpus deposit posted by " + s.staffId);
            addAudit(s.staffId, s.role, "SAVINGS_DEPOSIT", clusterId + " deposited Rs. " + Math.round(amount));
        }
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Savings updated\",\"receiptNo\":\"" + entry.receiptNo + "\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleRepayments(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireStaff(ex);
        if (s == null) return;

        String body = readBody(ex);
        String loanId = extractString(body, "loanId");
        double amount = extractDouble(body, "amount", 0);
        boolean isForeclosure = body.contains("\"foreclosure\":true");

        Loan loan = findLoan(loanId);
        if (loan == null || !"Active".equalsIgnoreCase(loan.status)) {
            sendJson(ex, 400, "{\"error\":\"Active loan not found\"}");
            return;
        }
        if (isForeclosure) amount = loan.outstanding;
        if (amount <= 0 || amount > loan.outstanding + 0.5) {
            sendJson(ex, 400, "{\"error\":\"Repayment must be between Rs. 1 and Rs. " + Math.round(loan.outstanding) + "\"}");
            return;
        }

        loan.outstanding = Math.max(0, loan.outstanding - amount);
        loan.overdueDays = 0;
        String note = isForeclosure
                ? "Early foreclosure (0% penalty) - " + loan.id + " closed (" + s.staffId + ")"
                : "Installment collected for " + loan.id + " by " + s.staffId;
        if (loan.outstanding <= 0.5) {
            loan.outstanding = 0;
            loan.status = "Closed";
            if (!isForeclosure) note = "Final settlement - " + loan.id + " closed (" + s.staffId + ")";
        }

        String ledgerType = isForeclosure ? "EARLY_FORECLOSURE" : "REPAYMENT";
        LedgerEntry entry = addLedger(loan.clusterId, ledgerType, amount, "Verified", note);
        addAudit(s.staffId, s.role, ledgerType, "Collected Rs. " + Math.round(amount) + " for " + loan.id + " (" + loan.clusterId + ")");
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Repayment recorded\",\"receipt\":{"
                + "\"receiptNo\":\"" + esc(entry.receiptNo) + "\","
                + "\"txnId\":\"" + esc(entry.id) + "\","
                + "\"loanId\":\"" + esc(loan.id) + "\","
                + "\"clusterId\":\"" + esc(loan.clusterId) + "\","
                + "\"collectedBy\":\"" + esc(s.staffId) + "\","
                + "\"amount\":" + Math.round(amount) + ","
                + "\"remainingBalance\":" + Math.round(loan.outstanding) + ","
                + "\"timestamp\":\"" + esc(entry.timestamp) + "\","
                + "\"loanStatus\":\"" + esc(loan.status) + "\""
                + "},\"data\":" + buildDashboardJson(s) + "}");
    }
    // Admin Governance Endpoints (Admin Role Only)

    private static synchronized void handleAdminClusters(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String id = extractString(body, "id").toUpperCase();
        String district = extractString(body, "district");
        String sector = extractString(body, "sector");
        int members = (int) extractDouble(body, "members", 10);
        double savings = extractDouble(body, "savingsBalance", 10000);

        if (id.isEmpty() || district.isEmpty() || sector.isEmpty() || members < 1) {
            sendJson(ex, 400, "{\"error\":\"Cluster ID, District, Sector, and valid Member count are required\"}");
            return;
        }

        Cluster existing = findCluster(id);
        if (existing != null) {
            existing.district = district;
            existing.sector = sector;
            existing.members = members;
            addAudit(s.staffId, s.role, "CLUSTER_UPDATED", "Updated cluster " + id + " (" + district + ", " + sector + ")");
            saveAllToDisk();
            sendJson(ex, 200, "{\"message\":\"Cluster updated\",\"data\":" + buildDashboardJson(s) + "}");
            return;
        }

        String maskedAcc = "ACC-****-" + (1000 + new Random().nextInt(9000));
        Cluster c = new Cluster(id, district, sector, maskedAcc, members, Math.max(0, savings), "Active");
        clusters.add(c);
        if (savings > 0) addLedger(id, "SAVINGS_DEPOSIT", savings, "Verified", "Opening SHG/JLG corpus on onboarding");

        // Auto-provision Cluster User login (ClusterID / user123) if not already present
        if (findAccount(id) == null) {
            accounts.add(new UserAccount(id, sha256("user123"), "USER", "CL-" + district.substring(0, Math.min(3, district.length())).toUpperCase(), "Active", id));
        }

        addAudit(s.staffId, s.role, "CLUSTER_ONBOARDED", "Onboarded " + id + " (auto-provisioned USER login: " + id + " / user123)");
        saveAllToDisk();

        sendJson(ex, 201, "{\"message\":\"Cluster onboarded & member login created\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleClusterStatus(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String id = extractString(body, "id");
        String status = extractString(body, "status");
        Cluster c = findCluster(id);
        if (c == null) { sendJson(ex, 404, "{\"error\":\"Cluster not found\"}"); return; }

        c.status = "Inactive".equalsIgnoreCase(status) ? "Inactive" : "Active";
        addAudit(s.staffId, s.role, "CLUSTER_STATUS", "Marked cluster " + c.id + " as " + c.status);
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Cluster status updated\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleAdminPolicy(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        double mult = extractDouble(body, "savingsMultiplier", policySavingsMultiplier);
        double rate = extractDouble(body, "baseInterestRate", policyBaseInterestRate);
        double maxLoan = extractDouble(body, "maxLoanLimit", policyMaxLoanLimit);

        if (mult < 1.0 || mult > 10.0 || rate < 4.0 || rate > 30.0 || maxLoan < 10000) {
            sendJson(ex, 400, "{\"error\":\"Policy values out of institutional bounds\"}");
            return;
        }

        policySavingsMultiplier = mult;
        policyBaseInterestRate = rate;
        policyMaxLoanLimit = maxLoan;
        addAudit(s.staffId, s.role, "POLICY_UPDATED", "Updated policy: " + mult + "x, " + rate + "%, Cap Rs. " + Math.round(maxLoan));
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Lending policy updated\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleAdminStaff(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String staffId = extractString(body, "staffId").toUpperCase();
        String password = extractString(body, "password");
        String role = extractString(body, "role").toUpperCase();
        String branchCode = extractString(body, "branchCode").toUpperCase();
        String clusterId = extractString(body, "clusterId").toUpperCase();

        if (staffId.isEmpty() || password.length() < 4 || branchCode.isEmpty()) {
            sendJson(ex, 400, "{\"error\":\"Account ID, Password (min 4 chars), and Branch/Cluster Code are required\"}");
            return;
        }
        if (findAccount(staffId) != null) {
            sendJson(ex, 400, "{\"error\":\"Account ID already exists\"}");
            return;
        }
        if (!"ADMIN".equals(role) && !"OFFICER".equals(role) && !"USER".equals(role)) role = "OFFICER";
        if ("USER".equals(role)) {
            if (clusterId.isEmpty()) clusterId = staffId;
            if (findCluster(clusterId) == null) {
                sendJson(ex, 400, "{\"error\":\"USER accounts must link to an existing Cluster ID\"}");
                return;
            }
        } else {
            clusterId = "";
        }

        accounts.add(new UserAccount(staffId, sha256(password), role, branchCode, "Active", clusterId));
        addAudit(s.staffId, s.role, "ACCOUNT_CREATED", "Provisioned " + staffId + " (" + role + ", SHA-256)");
        saveAllToDisk();

        sendJson(ex, 201, "{\"message\":\"Account created\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleStaffStatus(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String staffId = extractString(body, "staffId");
        String status = extractString(body, "status");

        if (staffId.equalsIgnoreCase(s.staffId)) {
            sendJson(ex, 400, "{\"error\":\"You cannot disable your own active admin account\"}");
            return;
        }
        UserAccount target = findAccount(staffId);
        if (target == null) { sendJson(ex, 404, "{\"error\":\"Account not found\"}"); return; }

        target.status = "Disabled".equalsIgnoreCase(status) ? "Disabled" : "Active";
        addAudit(s.staffId, s.role, "ACCOUNT_STATUS", "Changed " + target.staffId + " status to " + target.status);
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Account status updated\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleToggleOverdue(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        String body = readBody(ex);
        String loanId = extractString(body, "loanId");
        int days = (int) extractDouble(body, "overdueDays", 35);

        Loan loan = findLoan(loanId);
        if (loan == null || !"Active".equalsIgnoreCase(loan.status)) {
            sendJson(ex, 400, "{\"error\":\"Active loan not found\"}");
            return;
        }

        loan.overdueDays = Math.max(0, days);
        addAudit(s.staffId, s.role, "RISK_SIMULATION", "Set " + loan.id + " overdue days to " + loan.overdueDays + "d");
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Overdue risk status updated\",\"data\":" + buildDashboardJson(s) + "}");
    }

    private static synchronized void handleAdminExport(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;
        addAudit(s.staffId, s.role, "SNAPSHOT_EXPORT", "Exported full institutional JSON snapshot");
        saveAllToDisk();
        sendJson(ex, 200, buildDashboardJson(s));
    }

    private static synchronized void handleAdminReset(HttpExchange ex) throws IOException {
        if (isPreflight(ex)) return;
        SessionInfo s = requireAdmin(ex);
        if (s == null) return;

        seedInitialData();
        addAudit(s.staffId, s.role, "DEMO_RESET", "Reset institutional dataset to clean initial state");
        saveAllToDisk();

        sendJson(ex, 200, "{\"message\":\"Demo data reset successfully\",\"data\":" + buildDashboardJson(s) + "}");
    }
    // Helpers & Role-Scoped JSON Builder

    private static LedgerEntry addLedger(String clusterId, String type, double amount, String status, String notes) {
        String id = "TXN-" + (txnSeq++);
        String receipt = "RCP-" + (8800 + (txnSeq % 1000));
        String now = LocalDateTime.now().format(TIME_FMT);
        LedgerEntry entry = new LedgerEntry(id, receipt, now, clusterId, type, amount, status, notes);
        ledger.add(0, entry);
        return entry;
    }

    private static void addAudit(String staffId, String role, String action, String details) {
        String id = "AUD-" + (auditSeq++);
        String now = LocalDateTime.now().format(TIME_FMT);
        auditLogs.add(0, new AuditLog(id, now, staffId, role, action, details));
        if (auditLogs.size() > 120) auditLogs.remove(auditLogs.size() - 1);
    }

    private static Cluster findCluster(String id) {
        for (Cluster c : clusters) if (c.id.equalsIgnoreCase(id)) return c;
        return null;
    }

    private static Loan findLoan(String id) {
        for (Loan l : loans) if (l.id.equalsIgnoreCase(id)) return l;
        return null;
    }

    private static UserAccount findAccount(String id) {
        for (UserAccount s : accounts) if (s.staffId.equalsIgnoreCase(id)) return s;
        return null;
    }

    private static String buildDashboardJson(SessionInfo user) {
        boolean isClusterUser = "USER".equalsIgnoreCase(user.role);

        // filter records for cluster user role
        List<Cluster> scopedClusters = new ArrayList<>();
        for (Cluster c : clusters) {
            if (!isClusterUser || c.id.equalsIgnoreCase(user.clusterId)) scopedClusters.add(c);
        }
        List<Loan> scopedLoans = new ArrayList<>();
        for (Loan l : loans) {
            if (!isClusterUser || l.clusterId.equalsIgnoreCase(user.clusterId)) scopedLoans.add(l);
        }
        List<LedgerEntry> scopedLedger = new ArrayList<>();
        for (LedgerEntry t : ledger) {
            if (!isClusterUser || t.clusterId.equalsIgnoreCase(user.clusterId)) scopedLedger.add(t);
        }

        double totalDisbursed = 0, totalOutstanding = 0, totalSavings = 0, par30Amount = 0;
        int activeLoans = 0, pendingLoans = 0;

        for (Loan l : scopedLoans) {
            if ("Active".equalsIgnoreCase(l.status) || "Closed".equalsIgnoreCase(l.status)) {
                totalDisbursed += l.amount;
            }
            if ("Active".equalsIgnoreCase(l.status)) {
                totalOutstanding += l.outstanding;
                activeLoans++;
                if (l.overdueDays >= 30) par30Amount += l.outstanding;
            } else if ("Pending".equalsIgnoreCase(l.status)) {
                pendingLoans++;
            }
        }
        for (Cluster c : scopedClusters) {
            if ("Active".equalsIgnoreCase(c.status)) totalSavings += c.savingsBalance;
        }

        double par30Rate = totalOutstanding > 0 ? Math.round((par30Amount / totalOutstanding) * 1000.0) / 10.0 : 0.0;
        double repaymentRate = Math.max(0.0, Math.round((100.0 - par30Rate - 1.2) * 10.0) / 10.0);
        if (par30Rate == 0.0) repaymentRate = 98.8;

        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"user\":{")
          .append("\"staffId\":\"").append(esc(user.staffId)).append("\",")
          .append("\"role\":\"").append(esc(user.role)).append("\",")
          .append("\"branchCode\":\"").append(esc(user.branchCode)).append("\",")
          .append("\"clusterId\":\"").append(esc(user.clusterId)).append("\"")
          .append("},");

        sb.append("\"policy\":{")
          .append("\"savingsMultiplier\":").append(policySavingsMultiplier).append(",")
          .append("\"baseInterestRate\":").append(policyBaseInterestRate).append(",")
          .append("\"maxLoanLimit\":").append(Math.round(policyMaxLoanLimit))
          .append("},");

        sb.append("\"kpis\":{")
          .append("\"totalDisbursed\":").append(Math.round(totalDisbursed)).append(",")
          .append("\"totalOutstanding\":").append(Math.round(totalOutstanding)).append(",")
          .append("\"totalSavings\":").append(Math.round(totalSavings)).append(",")
          .append("\"activeLoans\":").append(activeLoans).append(",")
          .append("\"pendingLoans\":").append(pendingLoans).append(",")
          .append("\"par30Rate\":").append(par30Rate).append(",")
          .append("\"repaymentRate\":").append(repaymentRate)
          .append("},");

        sb.append("\"clusters\":[");
        for (int i = 0; i < scopedClusters.size(); i++) {
            Cluster c = scopedClusters.get(i);
            if (i > 0) sb.append(",");
            sb.append("{")
              .append("\"id\":\"").append(esc(c.id)).append("\",")
              .append("\"district\":\"").append(esc(c.district)).append("\",")
              .append("\"sector\":\"").append(esc(c.sector)).append("\",")
              .append("\"accountMasked\":\"").append(esc(c.accountMasked)).append("\",")
              .append("\"members\":").append(c.members).append(",")
              .append("\"savingsBalance\":").append(Math.round(c.savingsBalance)).append(",")
              .append("\"status\":\"").append(esc(c.status)).append("\"")
              .append("}");
        }
        sb.append("],");

        sb.append("\"loans\":[");
        for (int i = 0; i < scopedLoans.size(); i++) {
            Loan l = scopedLoans.get(i);
            if (i > 0) sb.append(",");
            sb.append("{")
              .append("\"id\":\"").append(esc(l.id)).append("\",")
              .append("\"clusterId\":\"").append(esc(l.clusterId)).append("\",")
              .append("\"sector\":\"").append(esc(l.sector)).append("\",")
              .append("\"amount\":").append(Math.round(l.amount)).append(",")
              .append("\"outstanding\":").append(Math.round(l.outstanding)).append(",")
              .append("\"tenureMonths\":").append(l.tenureMonths).append(",")
              .append("\"interestRate\":").append(l.interestRate).append(",")
              .append("\"frequency\":\"").append(esc(l.frequency)).append("\",")
              .append("\"emi\":").append(Math.round(l.emi)).append(",")
              .append("\"status\":\"").append(esc(l.status)).append("\",")
              .append("\"createdAt\":\"").append(esc(l.createdAt)).append("\",")
              .append("\"overdueDays\":").append(l.overdueDays)
              .append("}");
        }
        sb.append("],");

        sb.append("\"ledger\":[");
        for (int i = 0; i < scopedLedger.size(); i++) {
            LedgerEntry t = scopedLedger.get(i);
            if (i > 0) sb.append(",");
            sb.append("{")
              .append("\"id\":\"").append(esc(t.id)).append("\",")
              .append("\"receiptNo\":\"").append(esc(t.receiptNo)).append("\",")
              .append("\"timestamp\":\"").append(esc(t.timestamp)).append("\",")
              .append("\"clusterId\":\"").append(esc(t.clusterId)).append("\",")
              .append("\"type\":\"").append(esc(t.type)).append("\",")
              .append("\"amount\":").append(Math.round(t.amount)).append(",")
              .append("\"status\":\"").append(esc(t.status)).append("\",")
              .append("\"notes\":\"").append(esc(t.notes)).append("\"")
              .append("}");
        }
        sb.append("],");

        sb.append("\"staff\":[");
        if ("ADMIN".equalsIgnoreCase(user.role)) {
            for (int i = 0; i < accounts.size(); i++) {
                UserAccount st = accounts.get(i);
                if (i > 0) sb.append(",");
                sb.append("{")
                  .append("\"staffId\":\"").append(esc(st.staffId)).append("\",")
                  .append("\"role\":\"").append(esc(st.role)).append("\",")
                  .append("\"branchCode\":\"").append(esc(st.branchCode)).append("\",")
                  .append("\"clusterId\":\"").append(esc(st.clusterId)).append("\",")
                  .append("\"status\":\"").append(esc(st.status)).append("\"")
                  .append("}");
            }
        }
        sb.append("],");

        sb.append("\"auditLogs\":[");
        if ("ADMIN".equalsIgnoreCase(user.role)) {
            for (int i = 0; i < auditLogs.size(); i++) {
                AuditLog a = auditLogs.get(i);
                if (i > 0) sb.append(",");
                sb.append("{")
                  .append("\"id\":\"").append(esc(a.id)).append("\",")
                  .append("\"timestamp\":\"").append(esc(a.timestamp)).append("\",")
                  .append("\"staffId\":\"").append(esc(a.staffId)).append("\",")
                  .append("\"role\":\"").append(esc(a.role)).append("\",")
                  .append("\"action\":\"").append(esc(a.action)).append("\",")
                  .append("\"details\":\"").append(esc(a.details)).append("\"")
                  .append("}");
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    private static boolean isPreflight(HttpExchange ex) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            addCorsHeaders(ex);
            ex.sendResponseHeaders(204, -1);
            return true;
        }
        return false;
    }

    private static void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Auth-Token");
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        addCorsHeaders(ex);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static void sendText(HttpExchange ex, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = is.read(buf)) != -1) baos.write(buf, 0, len);
            return baos.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String extractString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    private static double extractDouble(String json, String key, double fallback) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)\"?").matcher(json);
        if (m.find()) {
            try { return Double.parseDouble(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "");
    }
}
