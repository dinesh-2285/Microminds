const API_BASE = window.location.protocol === "file:" ? "http://localhost:8080/api" : "/api";

const authToken = sessionStorage.getItem("gs_token");
if (!authToken) window.location.href = "login.html";

let currentUser = JSON.parse(sessionStorage.getItem("gs_user") || '{"staffId":"MGR-01","role":"ADMIN","branchCode":"BR-GNT-01","clusterId":""}');
let isBackendOnline = false;
let isOfflineMode = false;
let currentLoanFilter = "All";

const isAdmin = () => currentUser && currentUser.role === "ADMIN";
const isOfficer = () => currentUser && currentUser.role === "OFFICER";
const isStaff = () => isAdmin() || isOfficer();
const isUser = () => currentUser && currentUser.role === "USER";

// language strings
const I18N = {
  en: {
    nav_overview: "Overview", nav_loans: "Microloans", nav_savings: "Micro-Savings",
    nav_repayments: "Repayments", nav_admin: "Admin Portal", btn_logout: "Logout",
    hero_title: "Rural Financial Inclusion & Microfinance Operations",
    hero_desc: "Structured microloans, SHG/JLG savings mobilization, and transparent repayment tracking across underserved rural clusters.",
    btn_originate: "+ Apply / Originate Loan", btn_print_report: "Print Report", btn_export_csv: "Export CSV",
    kpi_disbursed: "Total Disbursed Portfolio", kpi_outstanding: "Active Outstanding",
    kpi_savings: "SHG / JLG Savings Corpus", kpi_health: "Portfolio Repayment Health",
    ledger_title: "Privacy-Safe Transaction Ledger", loan_form_title: "Apply / Originate Microloan",
    savings_form_title: "Record Cluster Savings", repay_form_title: "Collect Loan Repayment"
  },
  te: {
    nav_overview: "అవలోకనం", nav_loans: "మైక్రోలోన్లు", nav_savings: "పొదుపు",
    nav_repayments: "చెల్లింపులు", nav_admin: "అడ్మిన్ పోర్టల్", btn_logout: "లాగ్ అవుట్",
    hero_title: "గ్రామీణ ఆర్థిక చేరిక & మైక్రోఫైనాన్స్ నిర్వహణ",
    hero_desc: "గ్రామీణ SHG/JLG సమూహాల కోసం సురక్షిత మైక్రోలోన్లు, పొదుపు మరియు పారదర్శక చెల్లింపుల వేదిక.",
    btn_originate: "+ కొత్త రుణం", btn_print_report: "నివేదిక ప్రింట్", btn_export_csv: "CSV డౌన్‌లోడ్",
    kpi_disbursed: "మొత్తం రుణ పంపిణీ", kpi_outstanding: "బకాయి మొత్తం",
    kpi_savings: "సమూహ పొదుపు నిధి", kpi_health: "రుణ చెల్లింపు ఆరోగ్యం",
    ledger_title: "లావాదేవీల ఆడిట్ లెడ్జర్", loan_form_title: "కొత్త మైక్రోలోన్ దరఖాస్తు",
    savings_form_title: "పొదుపు లావాదేవీ నమోదు", repay_form_title: "రుణ వాయిదా వసూలు"
  },
  hi: {
    nav_overview: "सारांश", nav_loans: "सूक्ष्म ऋण", nav_savings: "बचत",
    nav_repayments: "पुनर्भुगतान", nav_admin: "एडमिन पोर्टल", btn_logout: "लॉग आउट",
    hero_title: "ग्रामीण वित्तीय समावेशन एवं माइक्रोफाइनेंस प्रबंधन",
    hero_desc: "ग्रामीण SHG/JLG समूहों के लिए संरचित सूक्ष्म ऋण, बचत और पारदर्शी पुनर्भुगतान प्रणाली।",
    btn_originate: "+ नया ऋण", btn_print_report: "रिपोर्ट प्रिंट", btn_export_csv: "CSV निर्यात",
    kpi_disbursed: "कुल वितरित ऋण", kpi_outstanding: "बकाया राशि",
    kpi_savings: "समूह बचत कोष", kpi_health: "ऋण पुनर्भुगतान स्वास्थ्य",
    ledger_title: "लेन-देन ऑडिट लेजर", loan_form_title: "नया सूक्ष्म ऋण आवेदन",
    savings_form_title: "समूह बचत दर्ज करें", repay_form_title: "ऋण किस्त संग्रह"
  }
};

function applyLanguage(lang) {
  const dict = I18N[lang] || I18N.en;
  document.querySelectorAll("[data-i18n]").forEach(el => {
    const key = el.getAttribute("data-i18n");
    if (dict[key]) el.textContent = dict[key];
  });
  localStorage.setItem("gs_lang", lang);
}

// Offline Queue (Staff only)
function getOfflineQueue() {
  try { return JSON.parse(localStorage.getItem("gs_offline_queue") || "[]"); }
  catch (_) { return []; }
}
function saveOfflineQueue(q) {
  localStorage.setItem("gs_offline_queue", JSON.stringify(q));
  updateOfflineUI();
}
function updateOfflineUI() {
  if (!isStaff()) return;
  const q = getOfflineQueue();
  const toggleBtn = document.getElementById("offline-toggle-btn");
  const syncBtn = document.getElementById("sync-queue-btn");
  document.getElementById("queue-count").textContent = q.length;
  toggleBtn.textContent = isOfflineMode ? "Offline Mode" : "Online";
  toggleBtn.className = isOfflineMode ? "btn btn-warn btn-sm staff-only" : "btn btn-outline btn-sm staff-only";
  syncBtn.classList.toggle("hidden", q.length === 0 || isOfflineMode);
}

// fallback data when backend is not running
let state = {
  user: currentUser,
  policy: { savingsMultiplier: 4.0, baseInterestRate: 12.0, maxLoanLimit: 250000 },
  kpis: { totalDisbursed: 236000, totalOutstanding: 130500, totalSavings: 192000, activeLoans: 2, pendingLoans: 2, par30Rate: 0.0, repaymentRate: 98.8 },
  clusters: [
    { id: "SHG-GNT-204", district: "Guntur", sector: "Agriculture", accountMasked: "ACC-****-4821", members: 12, savingsBalance: 42000, status: "Active" },
    { id: "JLG-VJA-118", district: "Krishna", sector: "Dairy & Livestock", accountMasked: "ACC-****-7390", members: 8, savingsBalance: 28500, status: "Active" },
    { id: "CL-KRN-309", district: "Kurnool", sector: "Handloom & Crafts", accountMasked: "ACC-****-1954", members: 15, savingsBalance: 51000, status: "Active" },
    { id: "SHG-NLR-412", district: "Nellore", sector: "Rural Retail", accountMasked: "ACC-****-6208", members: 10, savingsBalance: 34000, status: "Active" },
    { id: "JLG-WGD-515", district: "West Godavari", sector: "Agriculture", accountMasked: "ACC-****-9142", members: 9, savingsBalance: 36500, status: "Active" }
  ],
  loans: [
    { id: "LN-1001", clusterId: "SHG-GNT-204", sector: "Agriculture", amount: 80000, outstanding: 48000, tenureMonths: 12, interestRate: 12.0, frequency: "Monthly", emi: 7108, status: "Active", createdAt: "2026-08-14 10:15", overdueDays: 0 },
    { id: "LN-1002", clusterId: "JLG-VJA-118", sector: "Dairy & Livestock", amount: 96000, outstanding: 82500, tenureMonths: 12, interestRate: 11.5, frequency: "Monthly", emi: 8510, status: "Active", createdAt: "2026-09-02 14:30", overdueDays: 0 },
    { id: "LN-1003", clusterId: "CL-KRN-309", sector: "Handloom & Crafts", amount: 120000, outstanding: 120000, tenureMonths: 18, interestRate: 12.0, frequency: "Monthly", emi: 7318, status: "Pending", createdAt: "2026-12-09 11:05", overdueDays: 0 },
    { id: "LN-1004", clusterId: "SHG-NLR-412", sector: "Rural Retail", amount: 60000, outstanding: 0, tenureMonths: 12, interestRate: 12.0, frequency: "Monthly", emi: 5331, status: "Closed", createdAt: "2026-01-20 09:40", overdueDays: 0 },
    { id: "LN-1005", clusterId: "JLG-WGD-515", sector: "Agriculture", amount: 95000, outstanding: 95000, tenureMonths: 12, interestRate: 12.0, frequency: "Seasonal", emi: 8441, status: "Pending", createdAt: "2026-12-10 16:20", overdueDays: 0 }
  ],
  ledger: [
    { id: "TXN-5005", receiptNo: "RCP-8805", timestamp: "2026-12-10 16:20", clusterId: "JLG-WGD-515", type: "LOAN_APPLICATION", amount: 95000, status: "Pending", notes: "Seasonal agri-input loan submitted" },
    { id: "TXN-5004", receiptNo: "RCP-8804", timestamp: "2026-12-10 09:30", clusterId: "SHG-NLR-412", type: "REPAYMENT", amount: 5331, status: "Verified", notes: "Final settlement - LN-1004 closed" },
    { id: "TXN-5003", receiptNo: "RCP-8803", timestamp: "2026-12-09 11:05", clusterId: "CL-KRN-309", type: "LOAN_APPLICATION", amount: 120000, status: "Pending", notes: "Handloom working capital (4x verified)" },
    { id: "TXN-5002", receiptNo: "RCP-8802", timestamp: "2026-12-08 15:45", clusterId: "JLG-VJA-118", type: "SAVINGS_DEPOSIT", amount: 4500, status: "Verified", notes: "Monthly SHG corpus contribution" },
    { id: "TXN-5001", receiptNo: "RCP-8801", timestamp: "2026-12-08 10:20", clusterId: "SHG-GNT-204", type: "REPAYMENT", amount: 7108, status: "Verified", notes: "Installment collected for LN-1001" }
  ],
  staff: [
    { staffId: "MGR-01", role: "ADMIN", branchCode: "BR-GNT-01", clusterId: "", status: "Active" },
    { staffId: "OFF-02", role: "OFFICER", branchCode: "BR-VJA-02", clusterId: "", status: "Active" },
    { staffId: "OFF-03", role: "OFFICER", branchCode: "BR-KRN-03", clusterId: "", status: "Active" },
    { staffId: "SHG-GNT-204", role: "USER", branchCode: "CL-GNT", clusterId: "SHG-GNT-204", status: "Active" },
    { staffId: "JLG-VJA-118", role: "USER", branchCode: "CL-VJA", clusterId: "JLG-VJA-118", status: "Active" }
  ],
  auditLogs: [
    { id: "AUD-9000", timestamp: "2026-12-10 09:00", staffId: "MGR-01", role: "ADMIN", action: "SYSTEM_INIT", details: "Initial setup" }
  ]
};

const inr = (num) => "₹" + Math.round(Number(num || 0)).toLocaleString("en-IN");

// API Client
async function syncWithJavaBackend() {
  const pill = document.getElementById("api-status-pill");
  const text = document.getElementById("api-status-text");
  try {
    const res = await fetch(`${API_BASE}/dashboard`, {
      headers: { "Authorization": `Bearer ${authToken}` },
      cache: "no-store"
    });
    if (res.status === 401) { sessionStorage.clear(); window.location.href = "login.html"; return; }
    if (!res.ok) throw new Error("Server unavailable");
    state = await res.json();
    if (state.user) {
      currentUser = state.user;
      sessionStorage.setItem("gs_user", JSON.stringify(currentUser));
    }
    isBackendOnline = true;
    pill.className = "status-pill online";
    text.textContent = "Java API: Live";
  } catch (err) {
    isBackendOnline = false;
    pill.className = "status-pill offline";
    text.textContent = "Local Demo Mode";
    if (isUser()) {
      const cid = currentUser.clusterId || currentUser.staffId;
      state.clusters = state.clusters.filter(c => c.id === cid);
      state.loans = state.loans.filter(l => l.clusterId === cid);
      state.ledger = state.ledger.filter(t => t.clusterId === cid);
    }
    recalcLocalKpis();
  }
  applyRoleUI();
  updateOfflineUI();
  renderAll();
}

async function postApi(endpoint, payload) {
  const res = await fetch(`${API_BASE}${endpoint}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Authorization": `Bearer ${authToken}` },
    body: JSON.stringify(payload)
  });
  if (res.status === 401) { sessionStorage.clear(); window.location.href = "login.html"; throw new Error("Session expired"); }
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || "Request failed");
  if (data.data) state = data.data;
  return data;
}

// 3-Tier RBAC UI Configuration
function applyRoleUI() {
  document.getElementById("user-staff-id").textContent = currentUser.staffId;
  const roleTag = document.getElementById("user-role-tag");
  roleTag.textContent = currentUser.role;
  roleTag.style.background = isAdmin() ? "#0f6b4a" : (isOfficer() ? "#475569" : "#d97706");

  document.body.classList.toggle("user-mode", isUser());

  if (isAdmin()) {
    document.getElementById("portal-role-subtitle").textContent = `Program Manager (Admin) | ${currentUser.branchCode}`;
  } else if (isOfficer()) {
    document.getElementById("portal-role-subtitle").textContent = `Credit Officer | ${currentUser.branchCode}`;
  } else {
    document.getElementById("portal-role-subtitle").textContent = `Cluster Member Portal | ${currentUser.clusterId || currentUser.staffId}`;
    document.getElementById("hero-eyebrow").textContent = `Cluster Self-Service Portal | ${currentUser.clusterId || currentUser.staffId}`;
    document.getElementById("kpi-disbursed-meta").textContent = "Your cluster's approved & settled loans";
    document.getElementById("ledger-subtitle").textContent = "Your cluster's verified transactions & printable receipts";
    document.getElementById("loans-table-subtitle").textContent = "Track your loan applications and inspect EMI schedules";
    document.getElementById("savings-dir-title").textContent = "My Cluster Savings Passbook Summary";
    document.getElementById("repay-table-subtitle").textContent = "Track repayment progress & view EMI amortization schedules";
    document.getElementById("loan-rate").readOnly = true;
  }

  document.querySelectorAll(".admin-only").forEach(el => el.classList.toggle("hidden", !isAdmin()));
  document.querySelectorAll(".staff-only").forEach(el => el.classList.toggle("hidden", !isStaff()));
}

function switchTab(tabName) {
  if (tabName === "admin" && !isAdmin()) { showToast("Admin privileges required."); return; }
  document.querySelectorAll(".nav-btn").forEach(b => b.classList.toggle("active", b.dataset.tab === tabName));
  document.querySelectorAll(".tab-panel").forEach(p => p.classList.toggle("active", p.id === `tab-${tabName}`));
}

// Master Render
function renderAll() {
  renderAlerts();
  renderKpis();
  if (isStaff()) {
    renderChart();
    renderSectorBars();
  }
  renderLedger();
  populateDropdowns();
  renderLoansTable();
  renderClustersTable();
  renderRepaymentsTable();
  if (isAdmin()) renderAdminPortal();
  updateLoanCalculator();
  updateRepayPreview();
}

function renderAlerts() {
  const strip = document.getElementById("alert-strip");
  const msgs = [];
  const pendingCount = state.loans.filter(l => l.status === "Pending").length;
  const overdueLoans = state.loans.filter(l => l.status === "Active" && (l.overdueDays || 0) >= 30);

  if (isStaff()) {
    const qLen = getOfflineQueue().length;
    if (qLen > 0) msgs.push(`${qLen} offline rural transaction(s) waiting to sync`);
    if (overdueLoans.length > 0) msgs.push(`PAR-30 Alert: ${overdueLoans.map(l => l.id).join(", ")} overdue 30+ days`);
    if (pendingCount > 0) msgs.push(`${pendingCount} microloan(s) awaiting underwriting`);
  } else {
    if (overdueLoans.length > 0) msgs.push(`Notice: Loan ${overdueLoans[0].id} has an overdue installment - please contact your Credit Officer.`);
    if (pendingCount > 0) msgs.push(`You have ${pendingCount} microloan request(s) pending Manager underwriting.`);
  }

  if (msgs.length === 0) { strip.classList.add("hidden"); return; }
  strip.classList.remove("hidden");
  strip.innerHTML = `
    <span>&#9888; ${msgs.join(" &nbsp;&bull;&nbsp; ")}</span>
    <button class="btn btn-outline btn-sm" onclick="switchTab('loans')">View Loans</button>`;
}

function renderKpis() {
  document.getElementById("kpi-disbursed").textContent = inr(state.kpis.totalDisbursed);
  document.getElementById("kpi-outstanding").textContent = inr(state.kpis.totalOutstanding);
  document.getElementById("kpi-active-count").textContent = `${state.kpis.activeLoans} active microloan(s)`;
  document.getElementById("kpi-savings").textContent = inr(state.kpis.totalSavings);
  document.getElementById("kpi-policy-meta").textContent = `Unlocks ${state.policy.savingsMultiplier}x credit (Cap ${inr(state.policy.maxLoanLimit)})`;

  const par30 = Number(state.kpis.par30Rate || 0);
  document.getElementById("kpi-repayment").textContent = `${state.kpis.repaymentRate || 98.8}%`;
  document.getElementById("kpi-par30-meta").textContent = `PAR-30: ${par30}% | ${par30 > 5 ? "Elevated Risk" : "Low Risk"}`;
  document.getElementById("kpi-health-card").classList.toggle("risk-high", par30 > 5);

  document.getElementById("loan-policy-subtitle").textContent = `Active Policy: ${state.policy.savingsMultiplier}x savings cap | Base ${state.policy.baseInterestRate}% p.a.`;
  document.getElementById("elig-rule-label").textContent = `Max Eligible (${state.policy.savingsMultiplier}x Rule)`;
}

function renderChart() {
  const months = [
    { m: "Jul", d: 110, c: 95 }, { m: "Aug", d: 145, c: 122 }, { m: "Sep", d: 130, c: 128 },
    { m: "Oct", d: 165, c: 140 }, { m: "Nov", d: 180, c: 158 },
    { m: "Dec", d: Math.max(120, Math.round(state.kpis.totalDisbursed / 1000)), c: 162 }
  ];
  const maxVal = Math.max(...months.map(x => Math.max(x.d, x.c)), 200);
  const w = 540, h = 200, padB = 28, padT = 16, chartH = h - padB - padT, groupW = w / months.length;

  let bars = "";
  months.forEach((item, i) => {
    const x = i * groupW + 24;
    const h1 = (item.d / maxVal) * chartH, h2 = (item.c / maxVal) * chartH;
    bars += `<g>
      <rect x="${x}" y="${padT + chartH - h1}" width="18" height="${h1}" rx="4" fill="#0f6b4a"><title>${item.m} Disbursed: ₹${item.d}k</title></rect>
      <rect x="${x + 22}" y="${padT + chartH - h2}" width="18" height="${h2}" rx="4" fill="#d97706"><title>${item.m} Collected: ₹${item.c}k</title></rect>
      <text x="${x + 20}" y="${h - 8}" text-anchor="middle" font-size="11" fill="#5a6d63">${item.m}</text>
    </g>`;
  });
  document.getElementById("chart-container").innerHTML = `<svg viewBox="0 0 ${w} ${h}" width="100%" height="200"><line x1="10" y1="${padT + chartH}" x2="${w - 10}" y2="${padT + chartH}" stroke="#dce5df" />${bars}</svg>`;
}

function renderSectorBars() {
  const totals = {}; let grand = 0;
  state.loans.filter(l => l.status === "Active" || l.status === "Pending").forEach(l => {
    totals[l.sector] = (totals[l.sector] || 0) + l.amount; grand += l.amount;
  });
  const container = document.getElementById("sector-bars");
  if (!grand) { container.innerHTML = `<p class="muted">No active or pending loans.</p>`; return; }
  container.innerHTML = Object.entries(totals).sort((a, b) => b[1] - a[1]).map(([sector, amt]) => {
    const pct = Math.round((amt / grand) * 100);
    return `<div><div class="bar-row-head"><span>${sector}</span><span>${inr(amt)} (${pct}%)</span></div><div class="bar-track"><div class="bar-fill" style="width:${pct}%"></div></div></div>`;
  }).join("");
}

function renderLedger() {
  const q = (document.getElementById("ledger-search").value || "").toLowerCase();
  const rows = state.ledger.filter(t => `${t.id} ${t.receiptNo} ${t.clusterId} ${t.type} ${t.notes}`.toLowerCase().includes(q));
  document.getElementById("ledger-tbody").innerHTML = rows.map(t => `
    <tr>
      <td><strong>${t.id}</strong><br><small class="muted">${t.receiptNo}</small></td>
      <td>${t.timestamp}</td>
      <td><button class="link-btn" onclick="openClusterDrawer('${t.clusterId}')">${t.clusterId}</button></td>
      <td>${t.type.replace(/_/g, " ")}</td>
      <td><strong>${inr(t.amount)}</strong></td>
      <td><span class="status-tag st-${t.status.toLowerCase()}">${t.status}</span></td>
      <td>
        ${t.notes}
        ${t.status === "Verified"
          ? `<br><button class="link-btn" style="font-size:0.76rem" onclick="viewLedgerReceipt('${t.id}')">Print Receipt</button>`
          : ""}
      </td>
    </tr>`).join("") || `<tr><td colspan="7" class="muted">No matching ledger records.</td></tr>`;
}

function populateDropdowns() {
  const activeClusters = state.clusters.filter(c => c.status === "Active");
  const opts = activeClusters.map(c => `<option value="${c.id}">${c.id} &mdash; ${c.district} (${c.sector})</option>`).join("");
  const loanSel = document.getElementById("loan-cluster"), savSel = document.getElementById("savings-cluster");
  const prevLoan = loanSel.value, prevSav = savSel.value;
  loanSel.innerHTML = opts || `<option value="">No active clusters</option>`;
  savSel.innerHTML = opts || `<option value="">No active clusters</option>`;
  if (prevLoan && activeClusters.some(c => c.id === prevLoan)) loanSel.value = prevLoan;
  if (prevSav && activeClusters.some(c => c.id === prevSav)) savSel.value = prevSav;

  const repaySel = document.getElementById("repay-loan");
  const prevRepay = repaySel.value;
  const activeLoans = state.loans.filter(l => l.status === "Active");
  repaySel.innerHTML = activeLoans.length
    ? activeLoans.map(l => `<option value="${l.id}">${l.id} &mdash; ${l.clusterId} (Bal: ${inr(l.outstanding)})</option>`).join("")
    : `<option value="">No active loans available</option>`;
  if (prevRepay && activeLoans.some(l => l.id === prevRepay)) repaySel.value = prevRepay;
}

function renderLoansTable() {
  const list = currentLoanFilter === "All" ? state.loans : state.loans.filter(l => l.status === currentLoanFilter);
  document.getElementById("loans-tbody").innerHTML = list.map(l => {
    const isOverdue = l.status === "Active" && (l.overdueDays || 0) >= 30;
    return `
      <tr>
        <td><strong>${l.id}</strong><br><small class="muted">${l.createdAt}</small></td>
        <td><button class="link-btn" onclick="openClusterDrawer('${l.clusterId}')">${l.clusterId}</button><br><small class="muted">${l.sector}</small></td>
        <td>${inr(l.amount)}</td>
        <td><strong>${inr(l.outstanding)}</strong></td>
        <td>${inr(l.emi)}<br><small class="muted">${l.tenureMonths}m &bull; ${l.interestRate}%</small></td>
        <td>
          <span class="status-tag st-${isOverdue ? "overdue" : l.status.toLowerCase()}">
            ${isOverdue ? `Overdue ${l.overdueDays}d` : l.status}
          </span>
        </td>
        <td>
          <div class="action-group">
            <button class="btn btn-outline btn-sm" onclick="openScheduleModal('${l.id}')">Schedule</button>
            ${l.status === "Pending" && isAdmin()
              ? `<button class="btn btn-primary btn-sm" onclick="handleLoanDecision('${l.id}','approve')">Approve</button>
                 <button class="btn btn-danger btn-sm" onclick="confirmLoanReject('${l.id}')">Reject</button>`
              : ""}
            ${l.status === "Active" && isAdmin()
              ? `<button class="btn ${isOverdue ? "btn-outline" : "btn-warn"} btn-sm" onclick="toggleOverdueSim('${l.id}', ${isOverdue ? 0 : 35})">
                   ${isOverdue ? "Clear Risk" : "Sim PAR-30"}
                 </button>`
              : ""}
          </div>
        </td>
      </tr>`;
  }).join("") || `<tr><td colspan="7" class="muted">No loans in this status.</td></tr>`;
}

function renderClustersTable() {
  document.getElementById("clusters-tbody").innerHTML = state.clusters.map(c => {
    const cap = Math.min(c.savingsBalance * state.policy.savingsMultiplier, state.policy.maxLoanLimit);
    return `
      <tr>
        <td><button class="link-btn" onclick="openClusterDrawer('${c.id}')">${c.id}</button></td>
        <td>${c.district}</td><td>${c.sector}</td><td><code>${c.accountMasked}</code></td>
        <td>${c.members}</td><td><strong>${inr(c.savingsBalance)}</strong></td>
        <td><strong style="color:var(--primary)">${inr(cap)}</strong></td>
        <td><span class="status-tag st-${c.status.toLowerCase()}">${c.status}</span></td>
      </tr>`;
  }).join("");
}

function renderRepaymentsTable() {
  const active = state.loans.filter(l => l.status === "Active");
  document.getElementById("repayments-tbody").innerHTML = active.map(l => {
    const pct = Math.min(100, Math.round(((l.amount - l.outstanding) / l.amount) * 100));
    const isOverdue = (l.overdueDays || 0) >= 30;
    return `
      <tr>
        <td><strong>${l.id}</strong></td>
        <td><button class="link-btn" onclick="openClusterDrawer('${l.clusterId}')">${l.clusterId}</button></td>
        <td>${inr(l.amount)}</td><td><strong>${inr(l.outstanding)}</strong></td><td>${inr(l.emi)}</td>
        <td>
          <div class="progress-mini"><div style="width:${pct}%"></div></div>
          <small class="muted">${pct}% repaid ${isOverdue ? "| <strong style='color:var(--danger)'>PAR-30</strong>" : ""}</small>
        </td>
        <td>
          <div class="action-group">
            ${isStaff() ? `<button class="btn btn-primary btn-sm" onclick="prefillRepayment('${l.id}')">Collect</button>` : ""}
            <button class="btn btn-outline btn-sm" onclick="openScheduleModal('${l.id}')">Schedule</button>
          </div>
        </td>
      </tr>`;
  }).join("") || `<tr><td colspan="7" class="muted">All active loans have been settled.</td></tr>`;
}

function renderAdminPortal() {
  document.getElementById("pol-multiplier").value = state.policy.savingsMultiplier;
  document.getElementById("pol-rate").value = state.policy.baseInterestRate;
  document.getElementById("pol-max-loan").value = state.policy.maxLoanLimit;

  document.getElementById("admin-clusters-tbody").innerHTML = state.clusters.map(c => `
    <tr>
      <td><button class="link-btn" onclick="openClusterDrawer('${c.id}')">${c.id}</button></td>
      <td>${c.district}</td><td>${c.sector}</td><td>${c.members}</td>
      <td><strong>${inr(c.savingsBalance)}</strong></td>
      <td><span class="status-tag st-${c.status.toLowerCase()}">${c.status}</span></td>
      <td>
        <div class="action-group">
          <button class="btn btn-outline btn-sm" onclick="loadClusterIntoForm('${c.id}')">Edit</button>
          <button class="btn ${c.status === "Active" ? "btn-danger" : "btn-primary"} btn-sm"
            onclick="confirmClusterToggle('${c.id}','${c.status === "Active" ? "Inactive" : "Active"}')">
            ${c.status === "Active" ? "Deactivate" : "Activate"}
          </button>
        </div>
      </td>
    </tr>`).join("");

  document.getElementById("admin-staff-tbody").innerHTML = (state.staff || []).map(st => {
    const bg = st.role === "ADMIN" ? "#0f6b4a" : (st.role === "OFFICER" ? "#475569" : "#d97706");
    return `
      <tr>
        <td><strong>${st.staffId}</strong></td>
        <td><span class="role-tag" style="background:${bg}">${st.role}</span></td>
        <td><code>${st.branchCode}</code>${st.clusterId ? ` <small class="muted">(${st.clusterId})</small>` : ""}</td>
        <td><span class="status-tag st-${st.status.toLowerCase()}">${st.status}</span></td>
        <td>
          ${st.staffId === currentUser.staffId ? `<span class="muted">Current Session</span>`
            : `<button class="btn ${st.status === "Active" ? "btn-danger" : "btn-primary"} btn-sm"
                 onclick="confirmStaffToggle('${st.staffId}','${st.status === "Active" ? "Disabled" : "Active"}')">
                 ${st.status === "Active" ? "Disable" : "Enable"}
               </button>`}
        </td>
      </tr>`;
  }).join("");

  document.getElementById("admin-audit-tbody").innerHTML = (state.auditLogs || []).map(a => `
    <tr>
      <td><code>${a.id}</code></td><td>${a.timestamp}</td><td><strong>${a.staffId}</strong></td>
      <td>${a.role}</td><td><strong>${a.action}</strong></td><td>${a.details}</td>
    </tr>`).join("") || `<tr><td colspan="6" class="muted">No audit logs recorded yet.</td></tr>`;
}

// Drawer, Schedule, Receipt & Password Modals
function openClusterDrawer(clusterId) {
  const c = state.clusters.find(x => x.id === clusterId);
  if (!c) return;
  const cLoans = state.loans.filter(l => l.clusterId === clusterId);
  const totalOut = cLoans.filter(l => l.status === "Active").reduce((s, l) => s + l.outstanding, 0);
  const creditCap = Math.min(c.savingsBalance * state.policy.savingsMultiplier, state.policy.maxLoanLimit);
  const utilPct = creditCap > 0 ? Math.min(100, Math.round((totalOut / creditCap) * 100)) : 0;

  document.getElementById("drawer-cluster-id").textContent = c.id;
  document.getElementById("drawer-cluster-meta").textContent = `${c.district} | ${c.sector} | ${c.members} Members | ${c.accountMasked}`;
  document.getElementById("drawer-body").innerHTML = `
    <div class="drawer-metrics">
      <div class="drawer-metric"><small>Savings Corpus</small><strong>${inr(c.savingsBalance)}</strong></div>
      <div class="drawer-metric"><small>Credit Ceiling (${state.policy.savingsMultiplier}x)</small><strong style="color:var(--primary)">${inr(creditCap)}</strong></div>
      <div class="drawer-metric"><small>Active Outstanding</small><strong>${inr(totalOut)}</strong></div>
      <div class="drawer-metric"><small>Credit Utilization</small><strong>${utilPct}%</strong></div>
    </div>
    <div>
      <h4 style="margin-bottom:8px;">Cluster Loans</h4>
      ${cLoans.length ? cLoans.map(l => `
        <div style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid #edf2ee;font-size:0.84rem;">
          <div><strong>${l.id}</strong> (${inr(l.amount)})<br><small class="muted">Bal: ${inr(l.outstanding)} &bull; EMI ${inr(l.emi)}</small></div>
          <span class="status-tag st-${l.status.toLowerCase()}">${l.status}</span>
        </div>`).join("") : `<p class="muted">No loans originated yet.</p>`}
    </div>`;
  document.getElementById("cluster-drawer").classList.remove("hidden");
}
function closeClusterDrawer() { document.getElementById("cluster-drawer").classList.add("hidden"); }

function openScheduleModal(loanId) {
  const l = state.loans.find(x => x.id === loanId);
  if (!l) return;
  document.getElementById("schedule-title").textContent = `EMI Amortization Schedule - ${l.id}`;
  document.getElementById("schedule-subtitle").textContent = `${l.clusterId} | Principal ${inr(l.amount)} | ${l.tenureMonths} Months @ ${l.interestRate}% p.a.`;
  const r = (l.interestRate / 100) / 12;
  const emi = r === 0 ? l.amount / l.tenureMonths : (l.amount * r * Math.pow(1 + r, l.tenureMonths)) / (Math.pow(1 + r, l.tenureMonths) - 1);
  let bal = l.amount, rows = "";
  for (let m = 1; m <= l.tenureMonths; m++) {
    const interest = bal * r;
    let principal = emi - interest;
    if (m === l.tenureMonths || principal > bal) principal = bal;
    const closing = Math.max(0, bal - principal);
    rows += `<tr><td><strong>Month ${m}</strong></td><td>${inr(bal)}</td><td><strong>${inr(principal + interest)}</strong></td><td>${inr(principal)}</td><td>${inr(interest)}</td><td>${inr(closing)}</td></tr>`;
    bal = closing;
  }
  document.getElementById("schedule-tbody").innerHTML = rows;
  document.getElementById("schedule-modal").classList.remove("hidden");
}
function closeScheduleModal() { document.getElementById("schedule-modal").classList.add("hidden"); }
function closePasswordModal() { document.getElementById("password-modal").classList.add("hidden"); }

function viewLedgerReceipt(txnId) {
  const t = state.ledger.find(x => x.id === txnId);
  if (!t) return;
  openReceiptModal({
    receiptNo: t.receiptNo, txnId: t.id, loanId: t.type.replace(/_/g, " "),
    clusterId: t.clusterId, collectedBy: "Verified Ledger", amount: t.amount,
    remainingBalance: null, timestamp: t.timestamp, loanStatus: t.status, notes: t.notes
  });
}

function openReceiptModal(r) {
  document.getElementById("receipt-body").innerHTML = `
    <div class="receipt-row"><span>Receipt No.</span><strong>${r.receiptNo}</strong></div>
    <div class="receipt-row"><span>Transaction ID</span><strong>${r.txnId}</strong></div>
    <div class="receipt-row"><span>Timestamp</span><span>${r.timestamp}</span></div>
    <div class="receipt-row"><span>Cluster ID</span><strong>${r.clusterId}</strong></div>
    <div class="receipt-row"><span>Reference</span><strong>${r.loanId}</strong></div>
    <div class="receipt-row"><span>Recorded By</span><strong>${r.collectedBy || currentUser.staffId}</strong></div>
    <div class="receipt-row"><span>Amount</span><strong style="color:var(--primary)">${inr(r.amount)}</strong></div>
    ${r.remainingBalance !== null && r.remainingBalance !== undefined ? `<div class="receipt-row"><span>Remaining Balance</span><strong>${inr(r.remainingBalance)}</strong></div>` : ""}
    ${r.notes ? `<div class="receipt-row"><span>Notes</span><span style="text-align:right;max-width:220px;">${r.notes}</span></div>` : ""}
    <div class="receipt-row"><span>Status</span><strong>${r.loanStatus}</strong></div>`;
  document.getElementById("receipt-modal").classList.remove("hidden");
}
function closeReceiptModal() { document.getElementById("receipt-modal").classList.add("hidden"); }
function printReceiptOnly() { document.body.classList.add("printing-receipt"); window.print(); document.body.classList.remove("printing-receipt"); }

// Calculators & Actions
function updateLoanCalculator() {
  const cluster = state.clusters.find(c => c.id === document.getElementById("loan-cluster").value);
  const amount = Number(document.getElementById("loan-amount").value) || 0;
  const tenure = Number(document.getElementById("loan-tenure").value) || 12;
  const rate = Number(document.getElementById("loan-rate").value) || state.policy.baseInterestRate;
  const savings = cluster ? cluster.savingsBalance : 0;
  const maxEligible = Math.min(savings * state.policy.savingsMultiplier, state.policy.maxLoanLimit);
  document.getElementById("elig-savings").textContent = inr(savings);
  document.getElementById("elig-max").textContent = inr(maxEligible);

  const r = (rate / 100) / 12;
  const emi = r === 0 ? amount / tenure : (amount * r * Math.pow(1 + r, tenure)) / (Math.pow(1 + r, tenure) - 1);
  document.getElementById("emi-preview-val").textContent = inr(isFinite(emi) ? emi : 0);

  const warn = document.getElementById("elig-warning"), btn = document.getElementById("loan-submit-btn");
  if (!cluster || amount > maxEligible || amount <= 0) {
    warn.textContent = !cluster ? "No active cluster selected." : `Exceeds policy limit (${inr(maxEligible)}).`;
    warn.classList.remove("hidden"); btn.disabled = true;
  } else {
    warn.classList.add("hidden"); btn.disabled = false;
  }
}

function updateRepayPreview() {
  if (!isStaff()) return;
  const loan = state.loans.find(l => l.id === document.getElementById("repay-loan").value);
  document.getElementById("repay-balance").textContent = loan ? inr(loan.outstanding) : "₹0";
  document.getElementById("repay-emi").textContent = loan ? inr(loan.emi) : "₹0";
  document.getElementById("foreclose-btn").disabled = !loan;
  const amtInput = document.getElementById("repay-amount");
  if (loan) {
    amtInput.max = loan.outstanding;
    if (!amtInput.value || Number(amtInput.value) > loan.outstanding) amtInput.value = Math.min(loan.emi, loan.outstanding);
  } else { amtInput.value = ""; }
}

function prefillRepayment(loanId) {
  document.getElementById("repay-loan").value = loanId;
  updateRepayPreview();
  const loan = state.loans.find(l => l.id === loanId);
  if (loan) document.getElementById("repay-amount").value = Math.min(loan.emi, loan.outstanding);
}

function openConfirm(title, message, onConfirm) {
  document.getElementById("confirm-title").textContent = title;
  document.getElementById("confirm-message").textContent = message;
  const modal = document.getElementById("confirm-modal");
  modal.classList.remove("hidden");
  document.getElementById("confirm-ok-btn").onclick = async () => { modal.classList.add("hidden"); await onConfirm(); };
  document.getElementById("confirm-cancel-btn").onclick = () => modal.classList.add("hidden");
}

function confirmLoanReject(loanId) {
  openConfirm("Reject Microloan?", `Decline ${loanId}? This will be logged in the audit trail.`, () => handleLoanDecision(loanId, "reject"));
}

async function handleLoanDecision(loanId, action) {
  try {
    if (isBackendOnline) await postApi(`/loans/${action}`, { loanId });
    else {
      const loan = state.loans.find(l => l.id === loanId);
      if (!loan) return;
      loan.status = action === "approve" ? "Active" : "Rejected";
      if (action === "reject") loan.outstanding = 0;
      addLocalLedger(loan.clusterId, action === "approve" ? "LOAN_DISBURSEMENT" : "LOAN_REJECTED", loan.amount, action === "approve" ? "Verified" : "Rejected", `${action}d ${loan.id}`);
      recalcLocalKpis();
    }
    showToast(`Loan ${loanId} ${action === "approve" ? "approved" : "rejected"}.`);
    renderAll();
  } catch (err) { showToast(err.message); }
}

async function toggleOverdueSim(loanId, days) {
  try {
    if (isBackendOnline) await postApi("/admin/loans/overdue", { loanId, overdueDays: days });
    else { const l = state.loans.find(x => x.id === loanId); if (l) l.overdueDays = days; recalcLocalKpis(); }
    showToast(days > 0 ? `Simulated ${days}d overdue on ${loanId} (PAR-30 updated).` : `Cleared overdue risk on ${loanId}.`);
    renderAll();
  } catch (err) { showToast(err.message); }
}

function loadClusterIntoForm(clusterId) {
  const c = state.clusters.find(x => x.id === clusterId);
  if (!c) return;
  document.getElementById("adm-cl-id").value = c.id;
  document.getElementById("adm-cl-district").value = c.district;
  document.getElementById("adm-cl-sector").value = c.sector;
  document.getElementById("adm-cl-members").value = c.members;
  document.getElementById("adm-cl-savings").value = c.savingsBalance;
  showToast(`Loaded ${c.id} for editing.`);
}

function confirmClusterToggle(clusterId, nextStatus) {
  openConfirm(`${nextStatus === "Inactive" ? "Deactivate" : "Activate"} Cluster?`, `Set ${clusterId} status to ${nextStatus}?`, async () => {
    try {
      if (isBackendOnline) await postApi("/admin/clusters/status", { id: clusterId, status: nextStatus });
      else { const c = state.clusters.find(x => x.id === clusterId); if (c) c.status = nextStatus; recalcLocalKpis(); }
      showToast(`Cluster ${clusterId} is now ${nextStatus}.`); renderAll();
    } catch (err) { showToast(err.message); }
  });
}

function confirmStaffToggle(staffId, nextStatus) {
  openConfirm(`${nextStatus === "Disabled" ? "Disable" : "Enable"} Account?`, `Change portal access for ${staffId} to ${nextStatus}?`, async () => {
    try {
      if (isBackendOnline) await postApi("/admin/staff/status", { staffId, status: nextStatus });
      else { const st = state.staff.find(x => x.staffId === staffId); if (st) st.status = nextStatus; }
      showToast(`Account ${staffId} is now ${nextStatus}.`); renderAll();
    } catch (err) { showToast(err.message); }
  });
}

// Local Fallback & Utilities
function recalcLocalKpis() {
  let dis = 0, out = 0, sav = 0, act = 0, pend = 0, parAmt = 0;
  state.loans.forEach(l => {
    if (l.status === "Active" || l.status === "Closed") dis += l.amount;
    if (l.status === "Active") { out += l.outstanding; act++; if ((l.overdueDays || 0) >= 30) parAmt += l.outstanding; }
    if (l.status === "Pending") pend++;
  });
  state.clusters.filter(c => c.status === "Active").forEach(c => sav += c.savingsBalance);
  const par30Rate = out > 0 ? Math.round((parAmt / out) * 1000) / 10 : 0;
  const repaymentRate = par30Rate === 0 ? 98.8 : Math.max(0, Math.round((100 - par30Rate - 1.2) * 10) / 10);
  state.kpis = { totalDisbursed: dis, totalOutstanding: out, totalSavings: sav, activeLoans: act, pendingLoans: pend, par30Rate, repaymentRate };
}

function addLocalLedger(clusterId, type, amount, status, notes) {
  const num = 5000 + state.ledger.length + 1;
  const entry = { id: `TXN-${num}`, receiptNo: `RCP-${8800 + state.ledger.length + 1}`, timestamp: new Date().toISOString().slice(0, 16).replace("T", " "), clusterId, type, amount, status, notes };
  state.ledger.unshift(entry); return entry;
}

function exportAuditCsv() {
  const headers = ["TxnID", "ReceiptNo", "Timestamp", "ClusterID", "Type", "Amount_INR", "Status", "Notes"];
  const rows = state.ledger.map(t => [t.id, t.receiptNo, t.timestamp, t.clusterId, t.type, t.amount, t.status, `"${t.notes}"`].join(","));
  downloadBlob([headers.join(","), ...rows].join("\n"), "graminsetu_ledger_report.csv", "text/csv;charset=utf-8;");
  showToast("Audit CSV exported.");
}

function downloadBlob(content, filename, mime) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([content], { type: mime }));
  a.download = filename; a.click();
}

function showToast(msg) {
  const t = document.getElementById("toast");
  t.textContent = msg; t.classList.remove("hidden");
  clearTimeout(window._toastTimer);
  window._toastTimer = setTimeout(() => t.classList.add("hidden"), 3400);
}

// Event Bindings
document.addEventListener("DOMContentLoaded", () => {
  const savedLang = localStorage.getItem("gs_lang") || "en";
  const langSel = document.getElementById("lang-select");
  langSel.value = savedLang;
  applyLanguage(savedLang);
  langSel.addEventListener("change", () => applyLanguage(langSel.value));

  document.getElementById("offline-toggle-btn").addEventListener("click", () => {
    isOfflineMode = !isOfflineMode;
    updateOfflineUI();
    showToast(isOfflineMode ? "Offline Rural Mode ON - transactions will queue locally." : "Back Online - ready to sync queued transactions.");
  });

  document.getElementById("sync-queue-btn").addEventListener("click", async () => {
    const queue = getOfflineQueue();
    if (!queue.length) return;
    let synced = 0;
    for (const item of queue) {
      try { if (isBackendOnline) await postApi(item.endpoint, item.payload); synced++; }
      catch (err) { showToast(`Sync error: ${err.message}`); }
    }
    saveOfflineQueue([]);
    showToast(`Synced ${synced} offline transaction(s) to server.`);
    syncWithJavaBackend();
  });

  document.querySelectorAll(".nav-btn").forEach(btn => btn.addEventListener("click", () => switchTab(btn.dataset.tab)));

  document.getElementById("change-pwd-open-btn").addEventListener("click", () => {
    document.getElementById("change-pwd-form").reset();
    document.getElementById("password-modal").classList.remove("hidden");
  });

  document.getElementById("change-pwd-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = { currentPassword: document.getElementById("cur-pwd").value, newPassword: document.getElementById("new-pwd").value };
    try {
      if (isBackendOnline) await postApi("/change-password", payload);
      closePasswordModal();
      showToast("Password updated securely (SHA-256).");
    } catch (err) { showToast(err.message); }
  });

  document.getElementById("logout-btn").addEventListener("click", () => {
    openConfirm("Sign Out of GraminSetu?", "End your current authenticated session?", async () => {
      try { if (isBackendOnline) await postApi("/logout", {}); } catch (_) {}
      sessionStorage.clear(); window.location.href = "login.html";
    });
  });

  document.getElementById("print-report-btn").addEventListener("click", () => { document.body.classList.remove("printing-receipt"); window.print(); });
  document.getElementById("export-csv-btn").addEventListener("click", exportAuditCsv);
  document.getElementById("ledger-search").addEventListener("input", renderLedger);
  ["loan-cluster", "loan-amount", "loan-tenure", "loan-rate"].forEach(id => document.getElementById(id).addEventListener("input", updateLoanCalculator));
  document.getElementById("repay-loan").addEventListener("change", updateRepayPreview);

  document.querySelectorAll("#loan-filters .pill").forEach(p => {
    p.addEventListener("click", () => {
      document.querySelectorAll("#loan-filters .pill").forEach(x => x.classList.remove("active"));
      p.classList.add("active"); currentLoanFilter = p.dataset.status; renderLoansTable();
    });
  });

  // Originate / Apply Loan (Allowed for Admin, Officer, and Cluster User)
  document.getElementById("loan-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const clusterId = document.getElementById("loan-cluster").value;
    const cluster = state.clusters.find(c => c.id === clusterId);
    const payload = {
      clusterId, sector: cluster ? cluster.sector : "Agriculture",
      amount: Number(document.getElementById("loan-amount").value),
      tenureMonths: Number(document.getElementById("loan-tenure").value),
      interestRate: Number(document.getElementById("loan-rate").value),
      frequency: document.getElementById("loan-frequency").value
    };
    try {
      if (isBackendOnline) { const res = await postApi("/loans", payload); showToast(`Loan ${res.loanId} submitted for underwriting.`); }
      else {
        const id = `LN-${1001 + state.loans.length}`;
        const r = (payload.interestRate / 100) / 12;
        const emi = Math.round((payload.amount * r * Math.pow(1 + r, payload.tenureMonths)) / (Math.pow(1 + r, payload.tenureMonths) - 1));
        state.loans.unshift({ ...payload, id, outstanding: payload.amount, emi, status: "Pending", createdAt: new Date().toISOString().slice(0, 16).replace("T", " "), overdueDays: 0 });
        addLocalLedger(clusterId, "LOAN_APPLICATION", payload.amount, "Pending", `Submitted ${id}`);
        showToast(`Loan ${id} submitted (Demo Mode).`);
      }
      renderAll();
    } catch (err) { showToast(err.message); }
  });

  // Record Savings (Staff Only)
  document.getElementById("savings-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = {
      clusterId: document.getElementById("savings-cluster").value,
      type: document.getElementById("savings-type").value,
      amount: Number(document.getElementById("savings-amount").value)
    };
    if (isOfflineMode) {
      const q = getOfflineQueue(); q.push({ endpoint: "/savings", payload }); saveOfflineQueue(q);
      showToast("Saved to Offline Rural Queue."); renderAlerts(); return;
    }
    try {
      if (isBackendOnline) await postApi("/savings", payload);
      else {
        const c = state.clusters.find(x => x.id === payload.clusterId);
        if (payload.type === "WITHDRAWAL" && payload.amount > c.savingsBalance) throw new Error("Insufficient balance");
        c.savingsBalance += payload.type === "WITHDRAWAL" ? -payload.amount : payload.amount;
        addLocalLedger(c.id, payload.type === "WITHDRAWAL" ? "SAVINGS_WITHDRAWAL" : "SAVINGS_DEPOSIT", payload.amount, "Verified", "Cluster corpus transaction");
        recalcLocalKpis();
      }
      showToast("Cluster savings updated."); renderAll();
    } catch (err) { showToast(err.message); }
  });

  // Collect Repayment (Staff Only)
  async function submitRepayment(foreclosure) {
    const loanId = document.getElementById("repay-loan").value;
    if (!loanId) return;
    const loan = state.loans.find(l => l.id === loanId);
    const amount = foreclosure && loan ? loan.outstanding : Number(document.getElementById("repay-amount").value);
    const payload = { loanId, amount, foreclosure };

    if (isOfflineMode) {
      const q = getOfflineQueue(); q.push({ endpoint: "/repayments", payload }); saveOfflineQueue(q);
      showToast("Repayment queued in Offline Rural Mode."); renderAlerts(); return;
    }
    try {
      if (isBackendOnline) {
        const res = await postApi("/repayments", payload);
        openReceiptModal(res.receipt);
      } else {
        if (!loan || amount > loan.outstanding) throw new Error("Invalid amount");
        loan.outstanding = Math.max(0, loan.outstanding - amount);
        loan.overdueDays = 0;
        if (loan.outstanding === 0) loan.status = "Closed";
        const entry = addLocalLedger(loan.clusterId, foreclosure ? "EARLY_FORECLOSURE" : "REPAYMENT", amount, "Verified", `Repayment for ${loan.id}`);
        recalcLocalKpis();
        openReceiptModal({
          receiptNo: entry.receiptNo, txnId: entry.id, loanId: loan.id, clusterId: loan.clusterId,
          collectedBy: currentUser.staffId, amount, remainingBalance: loan.outstanding, timestamp: entry.timestamp, loanStatus: loan.status
        });
      }
      showToast(foreclosure ? "Loan foreclosed with 0% penalty." : "Repayment recorded & receipt generated.");
      renderAll();
    } catch (err) { showToast(err.message); }
  }

  document.getElementById("repayment-form").addEventListener("submit", (e) => { e.preventDefault(); submitRepayment(false); });
  document.getElementById("foreclose-btn").addEventListener("click", () => {
    const loan = state.loans.find(l => l.id === document.getElementById("repay-loan").value);
    if (!loan) return;
    openConfirm("Confirm Early Foreclosure?", `Settle full remaining balance of ${inr(loan.outstanding)} for ${loan.id} with 0% penalty?`, () => submitRepayment(true));
  });

  // Admin Governance Forms
  document.getElementById("admin-cluster-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = {
      id: document.getElementById("adm-cl-id").value.trim().toUpperCase(),
      district: document.getElementById("adm-cl-district").value.trim(),
      sector: document.getElementById("adm-cl-sector").value,
      members: Number(document.getElementById("adm-cl-members").value),
      savingsBalance: Number(document.getElementById("adm-cl-savings").value)
    };
    try {
      if (isBackendOnline) await postApi("/admin/clusters", payload);
      else {
        const ex = state.clusters.find(c => c.id === payload.id);
        if (ex) { ex.district = payload.district; ex.sector = payload.sector; ex.members = payload.members; }
        else state.clusters.push({ ...payload, accountMasked: `ACC-****-${Math.floor(1000 + Math.random() * 9000)}`, status: "Active" });
        recalcLocalKpis();
      }
      showToast(`Cluster ${payload.id} saved (USER login ready: ${payload.id} / user123).`); e.target.reset(); renderAll();
    } catch (err) { showToast(err.message); }
  });

  document.getElementById("admin-policy-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = {
      savingsMultiplier: Number(document.getElementById("pol-multiplier").value),
      baseInterestRate: Number(document.getElementById("pol-rate").value),
      maxLoanLimit: Number(document.getElementById("pol-max-loan").value)
    };
    try {
      if (isBackendOnline) await postApi("/admin/policy", payload);
      else state.policy = payload;
      document.getElementById("loan-rate").value = payload.baseInterestRate;
      showToast("Lending policy updated."); renderAll();
    } catch (err) { showToast(err.message); }
  });

  document.getElementById("admin-staff-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const role = document.getElementById("adm-st-role").value;
    const id = document.getElementById("adm-st-id").value.trim().toUpperCase();
    const payload = {
      staffId: id,
      password: document.getElementById("adm-st-pwd").value,
      role,
      branchCode: document.getElementById("adm-st-branch").value.trim().toUpperCase(),
      clusterId: role === "USER" ? id : ""
    };
    try {
      if (isBackendOnline) await postApi("/admin/staff", payload);
      else state.staff.push({ staffId: payload.staffId, role: payload.role, branchCode: payload.branchCode, clusterId: payload.clusterId, status: "Active" });
      showToast(`Account ${payload.staffId} (${role}) created.`); e.target.reset(); renderAll();
    } catch (err) { showToast(err.message); }
  });

  document.getElementById("admin-export-json-btn").addEventListener("click", async () => {
    try {
      let snapshot = state;
      if (isBackendOnline) {
        const res = await fetch(`${API_BASE}/admin/export`, { headers: { "Authorization": `Bearer ${authToken}` } });
        if (res.ok) snapshot = await res.json();
      }
      downloadBlob(JSON.stringify(snapshot, null, 2), `graminsetu_snapshot_${new Date().toISOString().slice(0, 10)}.json`, "application/json");
      showToast("Full institutional JSON snapshot exported.");
    } catch (err) { showToast(err.message); }
  });

  document.getElementById("admin-reset-demo-btn").addEventListener("click", () => {
    openConfirm("Reset All Demo Data?", "Restore clusters, loans, ledger, accounts, and policy back to the clean initial dataset?", async () => {
      try {
        if (isBackendOnline) await postApi("/admin/reset", {});
        saveOfflineQueue([]);
        showToast("Demo dataset reset cleanly.");
        syncWithJavaBackend();
      } catch (err) { showToast(err.message); }
    });
  });

  syncWithJavaBackend();
});
