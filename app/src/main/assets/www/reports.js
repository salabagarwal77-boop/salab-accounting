const Reports = {
  amountInWords(num, includePaise = false) {
    const val = Number(num) || 0;
    const numInt = includePaise ? Math.floor(val) : Math.round(val);
    const paise = includePaise ? Math.round((val - Math.floor(val)) * 100) : 0;
    if (numInt === 0 && paise === 0) return 'Zero Only';
    num = numInt;
    const a = ['','One','Two','Three','Four','Five','Six','Seven','Eight','Nine','Ten','Eleven','Twelve','Thirteen','Fourteen','Fifteen','Sixteen','Seventeen','Eighteen','Nineteen'];
    const b = ['','','Twenty','Thirty','Forty','Fifty','Sixty','Seventy','Eighty','Ninety'];
    const two = n => n < 20 ? a[n] : b[Math.floor(n / 10)] + (n % 10 ? ' ' + a[n % 10] : '');
    const three = n => (n >= 100 ? a[Math.floor(n / 100)] + ' Hundred ' : '') + two(n % 100);
    let out = '';
    const cr = Math.floor(num / 10000000); num %= 10000000;
    const lk = Math.floor(num / 100000); num %= 100000;
    const th = Math.floor(num / 1000); num %= 1000;
    if (cr) out += three(cr) + ' Crore ';
    if (lk) out += two(lk) + ' Lakh ';
    if (th) out += two(th) + ' Thousand ';
    if (num) out += three(num);
    const rp = out.trim() || '';
    const ps = paise > 0 ? two(paise) + ' paise' : '';
    return [rp, (rp && ps ? 'and ' : '') + ps].filter(Boolean).join(' ') + ' Only';
  },

  printCurrentReport() {
    const title = ($('utilTitle') && $('utilTitle').textContent) ? $('utilTitle').textContent.trim() : 'Report';
    DB.exportPdf('utilBody', title);
  },

  open(view) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = (view === 'menu' ? 'none' : 'inline-block');
    const map = {
      menu: () => this.renderMenu(),
      dashboard: () => this.renderDashboard(),
      salerep: () => this.renderSaleReport(),
      purchrep: () => this.renderPurchaseReport(),
      partystmt: () => this.renderPartyStatement(),
      partyaging: () => this.renderPartyAging(),
      partyintel: () => this.renderPartyIntelligence(),
      itemhealth: () => this.renderItemHealth(),
      gstr1: () => this.renderGstr1(),
      gstr2: () => this.renderGstr2(),
      gstr3b: () => this.renderGstr3b(),
      gstr9: () => this.renderGstr9(),
      hsn: () => this.renderHsnSummary(),
      tcstds: () => this.renderTcsTds(),
      pnl: () => this.renderPnL(),
      billpnl: () => this.renderBillPnL(),
      partypnl: () => this.renderPartyPnL(),
      itempnl: () => this.renderItemPnL(),
      partyitems: () => this.renderPartyByItems(),
      expcat: () => this.renderExpenseReports(),
      mfgrep: () => this.renderMfgReport(),
      bs: () => this.renderBalanceSheet(),
      daybook: () => this.renderDayBook(),
      stock: () => this.renderStockSummary(),
      lowstock: () => this.renderLowStock(),
      cashbank: () => this.renderCashBank(),
      cheque: () => this.renderCheques(),
      loans: () => this.renderLoans(),
      assets: () => this.renderAssets()
    };
    if (map[view]) map[view]();
  },

  renderMenu() {
    $('utilTitle').textContent = 'All Business, Intelligence & GST Reports';
    $('utilBody').innerHTML = `
      <div style="font-size:11px;font-weight:700;color:var(--blue);margin-bottom:4px">INTELLIGENCE &amp; HEALTH ANALYSIS</div>
      <div class="row-item" onclick="Reports.open('itemhealth')"><b>Item Health Analysis (Good vs Bad Items)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('partyintel')"><b>Party Intelligence &amp; Health Score</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('partyaging')"><b>Party Aging Report (Overdue Days)</b><span>&rsaquo;</span></div>

      <div style="font-size:11px;font-weight:700;color:var(--blue);margin:10px 0 4px">TRANSACTION &amp; PARTY REPORTS</div>
      <div class="row-item" onclick="Reports.open('salerep')"><b>Sales Report (Date &amp; Party Filter + CSV)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('purchrep')"><b>Purchase Report (Date &amp; Supplier + CSV)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('partystmt')"><b>Party Statement (Full Running Khata)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('daybook')"><b>Day Book (All Transactions + CSV)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('dashboard')"><b>Business Dashboard</b><span>&rsaquo;</span></div>

      <div style="font-size:11px;font-weight:700;color:var(--blue);margin:10px 0 4px">PROFIT, STOCK &amp; FINANCIAL STATEMENTS</div>
      <div class="row-item" onclick="Reports.open('pnl')"><b>Profit &amp; Loss (P&amp;L) Statement</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('billpnl')"><b>Bill-Wise Profit Report</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('partypnl')"><b>Party-Wise Profit &amp; Loss</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('itempnl')"><b>Item-Wise Profit &amp; Loss</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('partyitems')"><b>Party Report by Items</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('expcat')"><b>Expense Category &amp; Item Report</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('mfgrep')"><b>Manufacturing &amp; Consumption Report</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('bs')"><b>Balance Sheet &amp; Net Worth</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('stock')"><b>Stock Summary &amp; Valuation</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('lowstock')"><b>Low Stock &amp; Expiry Alerts</b><span>&rsaquo;</span></div>

      <div style="font-size:11px;font-weight:700;color:var(--blue);margin:10px 0 4px">GST &amp; TAX REPORTS</div>
      <div class="row-item" onclick="Reports.open('gstr1')"><b>GSTR-1 Report (Sales GST + CSV)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('gstr2')"><b>GSTR-2 Report (Purchase ITC)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('gstr3b')"><b>GSTR-3B Summary (Outward vs ITC)</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('gstr9')"><b>GSTR-9 Annual Return Summary</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('hsn')"><b>Sale Summary by HSN / SAC</b><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Reports.open('tcstds')"><b>TCS Receivable &amp; TDS Payable/Receivable</b><span>&rsaquo;</span></div>
    `;
  },

  // 1. SALES REPORT WITH FILTERS & CSV
  renderSaleReport() {
    const parties = DB.firmParties();
    const curMonthStart = DB.today().slice(0, 8) + '01';
    $('utilTitle').textContent = 'Sales Report';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <div><label class="muted" style="font-size:10px">From Date</label><input class="inp" id="srFrom" type="date" value="${curMonthStart}" onchange="Reports.filterSaleRep()"></div>
        <div><label class="muted" style="font-size:10px">To Date</label><input class="inp" id="srTo" type="date" value="${DB.today()}" onchange="Reports.filterSaleRep()"></div>
      </div>
      <div style="display:flex;gap:6px;margin-bottom:8px">
        <select class="inp" id="srParty" style="margin:0;flex:1" onchange="Reports.filterSaleRep()">
          <option value="">All Parties</option>
          ${parties.map(p => `<option value="${p.id}">${p.name}</option>`).join('')}
        </select>
        <button class="btn-pill-blue" onclick="Reports.exportSaleRep()">Export CSV</button>
      </div>
      <div id="srSummaryBox" class="grid2" style="margin-bottom:8px"></div>
      <div id="srTableBox"></div>
    `;
    this.filterSaleRep();
  },

  getFilteredSales() {
    const from = $('srFrom') ? $('srFrom').value : '';
    const to = $('srTo') ? $('srTo').value : '';
    const pid = $('srParty') && $('srParty').value ? Number($('srParty').value) : null;
    return DB.firmTxns().filter(t => t.type === 'Sale' && (!from || t.date >= from) && (!to || t.date <= to) && (!pid || t.partyId === pid));
  },

  filterSaleRep() {
    const list = this.getFilteredSales();
    const totAmt = list.reduce((s, x) => s + x.total, 0);
    const totDue = list.reduce((s, x) => s + (x.balDue !== undefined ? x.balDue : (x.payStatus === 'credit' ? x.total : 0)), 0);
    $('srSummaryBox').innerHTML = `
      <div class="card"><div class="card-lbl">Total Sales (${list.length} Bills)</div><div class="card-val green">&#8377;${DB.fmtNum(totAmt)}</div></div>
      <div class="card"><div class="card-lbl">Unpaid / Balance Due</div><div class="card-val orange">&#8377;${DB.fmtNum(totDue)}</div></div>
    `;
    $('srTableBox').innerHTML = `<table class="tbl-rep">
      <tr><th>Inv#</th><th>Date</th><th>Party</th><th>Total</th><th>Due</th></tr>
      ${list.slice().reverse().map(s => {
        const due = s.balDue !== undefined ? s.balDue : (s.payStatus === 'credit' ? s.total : 0);
        return `<tr style="cursor:pointer" onclick="Vouchers.viewInvoice(${s.id})"><td>${s.no}</td><td>${DB.fmtDate(s.date)}</td><td>${s.partyName}</td><td>&#8377;${s.total}</td><td class="${due>0?'orange':'green'}">&#8377;${due}</td></tr>`;
      }).join('') || '<tr><td colspan="5">Is period me koi sale nahi hai</td></tr>'}
    </table>`;
  },

  exportSaleRep() {
    const rows = [['Invoice No','Date','Party','Taxable','GST','Total','Paid','Balance Due']];
    this.getFilteredSales().forEach(s => {
      const due = s.balDue !== undefined ? s.balDue : (s.payStatus === 'credit' ? s.total : 0);
      rows.push([s.no, s.date, s.partyName, s.taxableTotal, s.taxTotal, s.total, s.total - due, due]);
    });
    DB.exportCsv('Sales_Report', rows);
  },

  // 2. PURCHASE REPORT WITH FILTERS & CSV
  renderPurchaseReport() {
    const parties = DB.firmParties();
    const curMonthStart = DB.today().slice(0, 8) + '01';
    $('utilTitle').textContent = 'Purchase Report';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <div><label class="muted" style="font-size:10px">From Date</label><input class="inp" id="prFrom" type="date" value="${curMonthStart}" onchange="Reports.filterPurchRep()"></div>
        <div><label class="muted" style="font-size:10px">To Date</label><input class="inp" id="prTo" type="date" value="${DB.today()}" onchange="Reports.filterPurchRep()"></div>
      </div>
      <div style="display:flex;gap:6px;margin-bottom:8px">
        <select class="inp" id="prParty" style="margin:0;flex:1" onchange="Reports.filterPurchRep()">
          <option value="">All Suppliers</option>
          ${parties.map(p => `<option value="${p.id}">${p.name}</option>`).join('')}
        </select>
        <button class="btn-pill-blue" onclick="Reports.exportPurchRep()">Export CSV</button>
      </div>
      <div id="prSummaryBox" class="grid2" style="margin-bottom:8px"></div>
      <div id="prTableBox"></div>
    `;
    this.filterPurchRep();
  },

  getFilteredPurchases() {
    const from = $('prFrom') ? $('prFrom').value : '';
    const to = $('prTo') ? $('prTo').value : '';
    const pid = $('prParty') && $('prParty').value ? Number($('prParty').value) : null;
    return DB.firmTxns().filter(t => t.type === 'Purchase' && (!from || t.date >= from) && (!to || t.date <= to) && (!pid || t.partyId === pid));
  },

  filterPurchRep() {
    const list = this.getFilteredPurchases();
    const totAmt = list.reduce((s, x) => s + x.total, 0);
    const totItc = list.reduce((s, x) => s + x.taxTotal, 0);
    $('prSummaryBox').innerHTML = `
      <div class="card"><div class="card-lbl">Total Purchase (${list.length} Bills)</div><div class="card-val">&#8377;${DB.fmtNum(totAmt)}</div></div>
      <div class="card"><div class="card-lbl">Input GST (ITC)</div><div class="card-val green">&#8377;${DB.fmtNum(totItc)}</div></div>
    `;
    $('prTableBox').innerHTML = `<table class="tbl-rep">
      <tr><th>Bill#</th><th>Date</th><th>Supplier</th><th>Taxable</th><th>Total</th></tr>
      ${list.slice().reverse().map(p => `<tr style="cursor:pointer" onclick="Vouchers.viewInvoice(${p.id})"><td>${p.no}</td><td>${DB.fmtDate(p.date)}</td><td>${p.partyName}</td><td>&#8377;${p.taxableTotal}</td><td>&#8377;${p.total}</td></tr>`).join('') || '<tr><td colspan="5">Is period me koi purchase nahi hai</td></tr>'}
    </table>`;
  },

  exportPurchRep() {
    const rows = [['Bill No','Date','Supplier','Taxable','ITC GST','Total']];
    this.getFilteredPurchases().forEach(p => rows.push([p.no, p.date, p.partyName, p.taxableTotal, p.taxTotal, p.total]));
    DB.exportCsv('Purchase_Report', rows);
  },

  // 3. PARTY STATEMENT (FULL RUNNING KHATA LEDGER WITH RUNNING BALANCE & CSV)
  renderPartyStatement(prePid = null) {
    const parties = DB.firmParties();
    if (!parties.length) return ($('utilBody').innerHTML = '<p class="muted">Pehle Party add karein.</p>');
    const pid = prePid || parties[0].id;
    $('utilTitle').textContent = 'Party Statement (Khata Ledger)';
    $('utilBody').innerHTML = `
      <select class="inp" id="psPartySel" onchange="Reports.buildPartyStmt()">
        ${parties.map(p => `<option value="${p.id}" ${p.id===pid?'selected':''}>${p.name}</option>`).join('')}
      </select>
      <div class="grid2">
        <div><label class="muted" style="font-size:10px">From Date</label><input class="inp" id="psFrom" type="date" onchange="Reports.buildPartyStmt()"></div>
        <div><label class="muted" style="font-size:10px">To Date</label><input class="inp" id="psTo" type="date" value="${DB.today()}" onchange="Reports.buildPartyStmt()"></div>
      </div>
      <div style="display:flex;gap:6px;margin-bottom:8px">
        <button class="btn-pill-blue" onclick="Reports.exportPartyStmtCsv()">Export CSV</button>
        <button class="btn-pill-blue" onclick="Reports.sharePartyReminder()">Share Statement Summary</button>
      </div>
      <div id="psBodyBox"></div>
    `;
    this.buildPartyStmt();
  },

  buildPartyStmt() {
    const pid = Number($('psPartySel').value);
    const p = DB.firmParties().find(x => x.id === pid);
    if (!p) return;
    const from = $('psFrom').value;
    const to = $('psTo').value;
    const allTxns = DB.firmTxns().filter(t => t.partyId === pid || t.toPartyId === pid).sort((a, b) => a.date.localeCompare(b.date));

    // Calculate net effect of all transactions to deduce opening balance
    let netTxnDelta = 0;
    const rows = [];
    allTxns.forEach(t => {
      let dr = 0, cr = 0;
      if (t.type === 'Sale') { dr = t.total; cr = t.paidAmt || 0; }
      else if (t.type === 'Purchase') { cr = t.total; dr = t.paidAmt || 0; }
      else if (t.type === 'SaleReturn') { cr = t.total; }
      else if (t.type === 'PurchaseReturn') { dr = t.total; }
      else if (t.type === 'Payment-In') { cr = t.total + (t.payDisc || 0); }
      else if (t.type === 'Payment-Out') { dr = t.total + (t.payDisc || 0); }
      else if (t.type === 'PartyTransfer') {
        if (t.partyId === pid) cr = t.total;
        if (t.toPartyId === pid) dr = t.total;
      }
      netTxnDelta += (dr - cr);
      rows.push({ t, dr, cr });
    });

    const openingBal = +(p.bal - netTxnDelta).toFixed(2);
    let running = openingBal;
    const filteredRows = [];
    rows.forEach(r => {
      running = +(running + r.dr - r.cr).toFixed(2);
      if ((!from || r.t.date >= from) && (!to || r.t.date <= to)) {
        filteredRows.push({ ...r, balAfter: running });
      }
    });

    this._lastStmt = { party: p, openingBal, rows: filteredRows, closingBal: p.bal };
    $('psBodyBox').innerHTML = `
      <div style="background:#f8fafc;padding:8px 10px;border-radius:8px;font-size:12px;margin-bottom:8px;display:flex;justify-content:space-between">
        <span>Opening: <b>&#8377;${DB.fmtNum(Math.abs(openingBal))} ${openingBal>=0?'Dr':'Cr'}</b></span>
        <span>Closing: <b class="${p.bal>=0?'green':'orange'}">&#8377;${DB.fmtNum(Math.abs(p.bal))} ${p.bal>=0?"(You'll Get)":"(You'll Give)"}</b></span>
      </div>
      <table class="tbl-rep">
        <tr><th>Date</th><th>Particulars</th><th>Debit(+)</th><th>Credit(-)</th><th>Balance</th></tr>
        ${filteredRows.map(r => `<tr style="cursor:pointer" onclick="${r.t.items?`Vouchers.viewInvoice(${r.t.id})`:`Vouchers.editAnyTxn(${r.t.id})`}">
          <td>${DB.fmtDate(r.t.date)}</td>
          <td><b>${r.t.type}</b> ${r.t.no?'#'+r.t.no:''}</td>
          <td class="num">${r.dr ? '&#8377;' + r.dr : '-'}</td>
          <td class="num">${r.cr ? '&#8377;' + r.cr : '-'}</td>
          <td class="num"><b>&#8377;${Math.abs(r.balAfter)}</b> ${r.balAfter>=0?'Dr':'Cr'}</td>
        </tr>`).join('') || '<tr><td colspan="5">Is date range me koi entry nahi hai</td></tr>'}
      </table>
    `;
  },

  exportPartyStmtCsv() {
    if (!this._lastStmt) return;
    const s = this._lastStmt;
    const csvRows = [['Party', s.party.name], ['Opening Balance', s.openingBal], ['Date','Type','Ref No','Debit','Credit','Running Balance']];
    s.rows.forEach(r => csvRows.push([r.t.date, r.t.type, r.t.no || '', r.dr, r.cr, r.balAfter]));
    DB.exportCsv('Party_Statement_' + s.party.name, csvRows);
  },

  sharePartyReminder() {
    if (!this._lastStmt) return;
    const p = this._lastStmt.party;
    const f = DB.activeFirm();
    const msg = `Dear ${p.name},\nYour current ledger balance with *${f.name}* is Rs.${DB.fmtNum(Math.abs(p.bal))} (${p.bal>=0?'Receivable':'Payable'}).\nPlease arrange payment at your earliest convenience. Thank you!`;
    if (navigator.share) navigator.share({ title: 'Account Statement', text: msg }).catch(() => {});
    else if (navigator.clipboard) navigator.clipboard.writeText(msg).then(() => alert('Payment reminder copied to clipboard!'));
    else alert(msg);
  },

  // 4. PARTY AGING REPORT (0-30, 31-60, 61-90, 90+ DAYS OVERDUE)
  renderPartyAging() {
    const todayMs = new Date(DB.today()).getTime();
    const txns = DB.firmTxns();
    const agingList = DB.firmParties().filter(p => p.bal > 0).map(p => {
      // Find oldest unpaid sale invoices using FIFO against current balance
      const sales = txns.filter(t => t.partyId === p.id && t.type === 'Sale').sort((a, b) => b.date.localeCompare(a.date));
      let rem = p.bal;
      let b0_30 = 0, b31_60 = 0, b61_90 = 0, b90p = 0, maxDays = 0;

      sales.forEach(s => {
        if (rem <= 0) return;
        const alloc = Math.min(rem, s.total);
        rem -= alloc;
        const days = Math.max(0, Math.floor((todayMs - new Date(s.date).getTime()) / 86400000));
        if (days > maxDays) maxDays = days;
        if (days <= 30) b0_30 += alloc;
        else if (days <= 60) b31_60 += alloc;
        else if (days <= 90) b61_90 += alloc;
        else b90p += alloc;
      });
      if (rem > 0) {
        const days = p.lastDate ? Math.max(0, Math.floor((todayMs - new Date(p.lastDate).getTime()) / 86400000)) : 45;
        if (days > maxDays) maxDays = days;
        if (days <= 30) b0_30 += rem;
        else if (days <= 60) b31_60 += rem;
        else if (days <= 90) b61_90 += rem;
        else b90p += rem;
      }
      return { p, b0_30, b31_60, b61_90, b90p, maxDays };
    }).sort((a, b) => b.maxDays - a.maxDays);

    const tot0 = agingList.reduce((s, x) => s + x.b0_30, 0);
    const tot31 = agingList.reduce((s, x) => s + x.b31_60, 0);
    const tot61 = agingList.reduce((s, x) => s + x.b61_90, 0);
    const tot90 = agingList.reduce((s, x) => s + x.b90p, 0);

    $('utilTitle').textContent = 'Party Aging Report (Receivables)';
    this._agingExport = [['Party','Oldest Days','0-30 Days','31-60 Days','61-90 Days','90+ Days','Total Due'], ...agingList.map(x => [x.p.name, x.maxDays, Math.round(x.b0_30), Math.round(x.b31_60), Math.round(x.b61_90), Math.round(x.b90p), x.p.bal])];
    $('utilBody').innerHTML = `
      <button class="btn-pill-blue" style="margin-bottom:8px" onclick="DB.exportCsv('Party_Aging_Report',Reports._agingExport)">Export CSV</button>
      <div class="grid2" style="margin-bottom:8px">
        <div class="card"><div class="card-lbl">0-30 Days (Fresh)</div><div class="card-val green">&#8377;${DB.fmtNum(tot0)}</div></div>
        <div class="card"><div class="card-lbl">31-60 Days</div><div class="card-val amber">&#8377;${DB.fmtNum(tot31)}</div></div>
        <div class="card"><div class="card-lbl">61-90 Days</div><div class="card-val orange">&#8377;${DB.fmtNum(tot61)}</div></div>
        <div class="card"><div class="card-lbl">90+ Days (Critical)</div><div class="card-val red">&#8377;${DB.fmtNum(tot90)}</div></div>
      </div>
      <table class="tbl-rep">
        <tr><th>Party</th><th>0-30d</th><th>31-60d</th><th>61-90d</th><th>90d+</th></tr>
        ${agingList.map(x => `<tr style="cursor:pointer" onclick="Reports.renderPartyStatement(${x.p.id})">
          <td><b>${x.p.name}</b><br><small class="${x.maxDays>60?'red':'muted'}">Oldest: ${x.maxDays}d</small></td>
          <td class="num">${x.b0_30 ? '&#8377;'+Math.round(x.b0_30) : '-'}</td>
          <td class="num">${x.b31_60 ? '&#8377;'+Math.round(x.b31_60) : '-'}</td>
          <td class="num">${x.b61_90 ? '&#8377;'+Math.round(x.b61_90) : '-'}</td>
          <td class="num red">${x.b90p ? '&#8377;'+Math.round(x.b90p) : '-'}</td>
        </tr>`).join('') || '<tr><td colspan="5">Koi receivable balance pending nahi hai</td></tr>'}
      </table>
    `;
  },

  // 5. PARTY INTELLIGENCE & HEALTH SCORE (0-100 SCORE, PAYMENT BEHAVIOR, PROFIT & RISK GRADE)
  renderPartyIntelligence() {
    const todayMs = new Date(DB.today()).getTime();
    const txns = DB.firmTxns();
    const analyzed = DB.firmParties().map(p => {
      const pTxns = txns.filter(t => t.partyId === p.id);
      const sales = pTxns.filter(t => t.type === 'Sale');
      const totalSale = sales.reduce((s, t) => s + t.total, 0);
      const totalProfit = sales.reduce((s, t) => s + (t.estProfit || 0), 0);
      const daysSinceLast = p.lastDate ? Math.max(0, Math.floor((todayMs - new Date(p.lastDate).getTime()) / 86400000)) : 999;

      // Score calculation out of 100
      let score = 70;
      if (totalSale > 0) score += 10;
      if (totalProfit > 0) score += 10;
      if (p.bal <= 0) score += 10; // No overdue receivable
      else if (totalSale > 0 && (p.bal / totalSale) > 0.6) score -= 20; // High unpaid ratio
      if (daysSinceLast > 60 && p.bal > 0) score -= 25; // Stale overdue
      else if (daysSinceLast > 90) score -= 15; // Inactive customer
      if (p.creditLimit > 0 && p.bal > p.creditLimit) score -= 15;
      score = Math.max(10, Math.min(100, score));

      let badge = 'Regular', cls = 'green';
      if (score >= 85 && totalSale > 0) { badge = 'VIP / Star Party'; cls = 'green'; }
      else if (score < 50) { badge = 'High Risk / Overdue'; cls = 'red'; }
      else if (daysSinceLast > 60) { badge = 'Inactive / Follow-up'; cls = 'orange'; }

      return { p, totalSale, totalProfit, daysSinceLast, score, badge, cls };
    }).sort((a, b) => b.score - a.score);

    $('utilTitle').textContent = 'Party Intelligence & Health Score';
    this._intelExport = [['Party','Health Score','Grade','Total Sales','Est Profit','Current Balance'], ...analyzed.map(x => [x.p.name, x.score, x.badge, x.totalSale, x.totalProfit, x.p.bal])];
    $('utilBody').innerHTML = `<button class="btn-pill-blue" style="margin-bottom:8px" onclick="DB.exportCsv('Party_Health_Score',Reports._intelExport)">Export CSV</button>` + analyzed.map(x => `
      <div class="row-item" style="display:block" onclick="Reports.renderPartyStatement(${x.p.id})">
        <div style="display:flex;justify-content:space-between;align-items:center">
          <b>${x.p.name}</b>
          <span class="${x.cls}" style="font-size:11.5px;font-weight:800;padding:2px 8px;border-radius:12px;background:#f1f5f9">${x.badge} (${x.score}/100)</span>
        </div>
        <div class="row-sub" style="margin-top:5px">
          Total Sales: <b>&#8377;${DB.fmtNum(x.totalSale)}</b> &bull; Est. Profit: <b class="green">&#8377;${DB.fmtNum(x.totalProfit)}</b> &bull; Last Active: <b>${x.daysSinceLast===999?'Never':x.daysSinceLast+'d ago'}</b>
        </div>
        <div class="row-sub">Current Bal: <b>&#8377;${DB.fmtNum(Math.abs(x.p.bal))}</b> ${x.p.creditLimit ? '| Credit Limit: &#8377;' + x.p.creditLimit : ''}</div>
      </div>`).join('') || '<p class="muted">Abhi koi party add nahi hai.</p>';
  },

  // 6. ITEM HEALTH ANALYSIS (GOOD VS BAD ITEMS: STAR, CASH COW, SLOW, DEAD STOCK, LOSS-MAKING)
  renderItemHealth(filterTag = 'all') {
    const todayMs = new Date(DB.today()).getTime();
    const txns = DB.firmTxns();

    const itemsAnalysis = DB.firmItems().filter(i => i.type !== 'Service').map(it => {
      let soldQty = 0, soldRev = 0, retQty = 0, lastSaleDate = '';
      txns.forEach(t => {
        if (t.type === 'Sale') {
          (t.items || []).forEach(l => {
            if (l.id === it.id) {
              soldQty += l.qty * (l.convFactor || 1);
              soldRev += l.taxable;
              if (!lastSaleDate || t.date > lastSaleDate) lastSaleDate = t.date;
            }
          });
        }
        if (t.type === 'SaleReturn') {
          (t.items || []).forEach(l => {
            if (l.id === it.id) retQty += l.qty * (l.convFactor || 1);
          });
        }
      });

      const unitCost = it.purchRate || 0;
      const netProfit = +(soldRev - (soldQty * unitCost)).toFixed(2);
      const marginPct = soldRev > 0 ? +((netProfit / soldRev) * 100).toFixed(1) : (it.saleRate > 0 && unitCost > 0 ? +(((it.saleRate - unitCost) / it.saleRate) * 100).toFixed(1) : 0);
      const returnPct = soldQty > 0 ? +((retQty / soldQty) * 100).toFixed(1) : 0;
      const daysNoSale = lastSaleDate ? Math.max(0, Math.floor((todayMs - new Date(lastSaleDate).getTime()) / 86400000)) : 999;
      const blockedVal = +(it.stock * (unitCost || it.saleRate)).toFixed(0);

      let status = 'Good (Steady)', tag = 'good', cls = 'green';
      if (netProfit < 0 || (unitCost > 0 && it.saleRate < unitCost)) {
        status = 'BAD: Loss-Making'; tag = 'bad'; cls = 'red';
      } else if (returnPct >= 15) {
        status = 'BAD: High Returns (' + returnPct + '%)'; tag = 'bad'; cls = 'red';
      } else if (it.stock > 0 && (soldQty === 0 || daysNoSale >= 60)) {
        status = 'BAD: Dead Stock (' + (daysNoSale===999?'0 Sales':daysNoSale+'d') + ')'; tag = 'bad'; cls = 'red';
      } else if (soldQty > 0 && marginPct >= 15 && daysNoSale <= 30) {
        status = 'GOOD: Star Performer'; tag = 'good'; cls = 'green';
      } else if (soldQty > 0 && marginPct < 8) {
        status = 'AVG: Low Margin (' + marginPct + '%)'; tag = 'slow'; cls = 'amber';
      } else if (daysNoSale > 30) {
        status = 'SLOW: Low Velocity'; tag = 'slow'; cls = 'orange';
      }

      return { it, soldQty, soldRev, netProfit, marginPct, returnPct, daysNoSale, blockedVal, status, tag, cls };
    });

    const goodCnt = itemsAnalysis.filter(x => x.tag === 'good').length;
    const badCnt = itemsAnalysis.filter(x => x.tag === 'bad').length;
    const slowCnt = itemsAnalysis.filter(x => x.tag === 'slow').length;
    const filtered = filterTag === 'all' ? itemsAnalysis : itemsAnalysis.filter(x => x.tag === filterTag);

    $('utilTitle').textContent = 'Item Health Analysis (Good vs Bad)';
    this._itemHealthExport = [['Item','Status','Sold Qty','Net Profit','Margin %','Current Stock','Blocked Value'], ...itemsAnalysis.map(x => [x.it.name, x.status, x.soldQty, x.netProfit, x.marginPct, x.it.stock, x.blockedVal])];
    $('utilBody').innerHTML = `
      <button class="btn-pill-blue" style="margin-bottom:8px" onclick="DB.exportCsv('Item_Health_Analysis',Reports._itemHealthExport)">Export CSV</button>
      <div style="display:flex;gap:6px;margin-bottom:10px">
        <button class="btn-pill-blue" style="flex:1;${filterTag==='all'?'background:var(--blue);color:#fff':''}" onclick="Reports.renderItemHealth('all')">All (${itemsAnalysis.length})</button>
        <button class="btn-pill-blue" style="flex:1;${filterTag==='good'?'background:var(--green);color:#fff':'background:#dcfce7;color:var(--green)'}" onclick="Reports.renderItemHealth('good')">Good (${goodCnt})</button>
        <button class="btn-pill-blue" style="flex:1;${filterTag==='slow'?'background:var(--amber);color:#fff':'background:#fef3c7;color:var(--amber)'}" onclick="Reports.renderItemHealth('slow')">Slow (${slowCnt})</button>
        <button class="btn-pill-blue" style="flex:1;${filterTag==='bad'?'background:var(--red);color:#fff':'background:#fee2e2;color:var(--red)'}" onclick="Reports.renderItemHealth('bad')">Bad (${badCnt})</button>
      </div>
      ${filtered.map(x => `
        <div class="row-item" style="display:block" onclick="Inventory.showItemDetails(${x.it.id})">
          <div style="display:flex;justify-content:space-between;align-items:center">
            <b>${x.it.name}</b>
            <span class="${x.cls}" style="font-size:11px;font-weight:800;padding:2px 8px;border-radius:10px;background:#f8fafc;border:1px solid #e2e8f0">${x.status}</span>
          </div>
          <div class="row-sub" style="margin-top:4px">
            Sold: <b>${Number(x.soldQty.toFixed(1))} ${x.it.unit}</b> &bull; Profit: <b class="${x.netProfit>=0?'green':'red'}">&#8377;${DB.fmtNum(x.netProfit)} (${x.marginPct}%)</b> &bull; Stock: <b>${Number(x.it.stock.toFixed(1))} ${x.it.unit}</b>
          </div>
          <div class="row-sub">Blocked Stock Value: <b>&#8377;${DB.fmtNum(x.blockedVal)}</b> &bull; Last Sold: <b>${x.daysNoSale===999?'Never':x.daysNoSale+'d ago'}</b></div>
        </div>`).join('') || '<p class="muted">Is category me koi item nahi hai.</p>'}
    `;
  },

  calcCashBank() {
    let cash = 0;
    const banks = DB.firmBanks();
    const bankMap = {};
    banks.forEach(b => { bankMap[b.id] = Number(b.opening) || 0; });
    let defaultBank = 0;

    DB.firmTxns().forEach(t => {
      const addB = (bid, amt) => { if (bid && bankMap[bid] !== undefined) bankMap[bid] += amt; else defaultBank += amt; };
      if (t.items) {
        const paid = t.paidAmt !== undefined ? t.paidAmt : (t.payStatus !== 'credit' ? t.total : 0);
        if (paid > 0) {
          const dir = ['Purchase','SaleReturn'].includes(t.type) ? -1 : (['Sale','PurchaseReturn'].includes(t.type) ? 1 : 0);
          if (t.payMode === 'Bank / UPI' || t.payStatus === 'bank') addB(t.bankId, dir * paid);
          else cash += dir * paid;
        }
      } else {
        const isCash = t.mode === 'Cash';
        const isBank = t.mode === 'Bank / UPI';
        if (t.type === 'Payment-In' || t.type === 'OtherIncome') {
          if (isCash) cash += t.total; if (isBank) addB(t.bankId, t.total);
        }
        if (t.type === 'Payment-Out' || t.type === 'Expense') {
          if (isCash) cash -= t.total; if (isBank) addB(t.bankId, -t.total);
        }
        if (t.type === 'CashToBank') { cash -= t.total; addB(t.bankId, t.total); }
        if (t.type === 'BankToCash') { addB(t.bankId, -t.total); cash += t.total; }
        if (t.type === 'BankToBank') { addB(t.fromBankId, -t.total); addB(t.toBankId, t.total); }
        if (t.type === 'BankAdj') { addB(t.bankId, t.total); }
        if (t.type === 'CashAdjust') { cash += (t.adjType === 'reduce' ? -Number(t.total || 0) : Number(t.total || 0)); }
      }
    });
    const bankTotal = Object.values(bankMap).reduce((s, v) => s + v, 0) + defaultBank;
    return { cash, bankTotal, bankMap };
  },

  renderDashboard() {
    const parties = DB.firmParties();
    const items = DB.firmItems();
    const recv = parties.reduce((s, p) => s + (p.bal > 0 ? p.bal : 0), 0);
    const payb = parties.reduce((s, p) => s + (p.bal < 0 ? Math.abs(p.bal) : 0), 0);
    const stockVal = items.reduce((s, i) => s + (i.stock * (i.purchRate || i.saleRate)), 0);
    const cb = this.calcCashBank();

    $('utilTitle').textContent = 'Business Dashboard';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <div class="card"><div class="card-lbl">To Receive</div><div class="card-val green">&#8377;${DB.fmtNum(recv)}</div></div>
        <div class="card"><div class="card-lbl">To Pay</div><div class="card-val orange">&#8377;${DB.fmtNum(payb)}</div></div>
        <div class="card"><div class="card-lbl">Cash-in-Hand</div><div class="card-val">&#8377;${DB.fmtNum(cb.cash)}</div></div>
        <div class="card"><div class="card-lbl">All Banks Bal</div><div class="card-val">&#8377;${DB.fmtNum(cb.bankTotal)}</div></div>
      </div>
      <div class="row-item" style="margin-top:10px"><span>Closing Stock Valuation</span><b>&#8377; ${DB.fmtNum(stockVal)}</b></div>
      <button class="btn-outline" onclick="Reports.open('menu')">Open All Detailed Reports</button>
    `;
  },

  renderGstr1() {
    const sales = DB.firmTxns().filter(t => t.type === 'Sale');
    const b2b = sales.filter(t => t.partyGstin && t.partyGstin.length >= 10);
    const b2c = sales.filter(t => !t.partyGstin || t.partyGstin.length < 10);
    const sum = arr => arr.reduce((a, b) => ({ taxb: a.taxb + b.taxableTotal, tax: a.tax + b.taxTotal, tot: a.tot + b.total }), { taxb: 0, tax: 0, tot: 0 });
    const sB2b = sum(b2b), sB2c = sum(b2c);
    $('utilTitle').textContent = 'GSTR-1 Outward Supplies';
    $('utilBody').innerHTML = `
      <div style="display:flex;gap:8px;margin-bottom:8px">
        <button class="btn-pill-blue" onclick="DB.exportCsv('GSTR1_Report',[['InvNo','Date','Party','GSTIN','State','Taxable','GST','Total'],...DB.firmTxns().filter(t=>t.type==='Sale').map(s=>[s.no,s.date,s.partyName,s.partyGstin||'B2C',s.partyState,s.taxableTotal,s.taxTotal,s.total])])">Export CSV</button>
        <button class="btn-pill-blue" style="background:#059669;color:#fff" onclick="Reports.exportGstr1Json()">Export GSTR-1 JSON</button>
      </div>
      <table class="tbl-rep">
        <tr><th>Category</th><th>Bills</th><th>Taxable</th><th>GST</th><th>Total</th></tr>
        <tr><td>B2B (With GSTIN)</td><td>${b2b.length}</td><td>&#8377;${sB2b.taxb.toFixed(0)}</td><td>&#8377;${sB2b.tax.toFixed(0)}</td><td>&#8377;${sB2b.tot}</td></tr>
        <tr><td>B2C (Unregistered)</td><td>${b2c.length}</td><td>&#8377;${sB2c.taxb.toFixed(0)}</td><td>&#8377;${sB2c.tax.toFixed(0)}</td><td>&#8377;${sB2c.tot}</td></tr>
      </table>
      <table class="tbl-rep">
        <tr><th>Inv#</th><th>Date</th><th>Party / GSTIN</th><th>Taxable</th><th>Tax</th></tr>
        ${sales.map(s => `<tr><td>${s.no}</td><td>${DB.fmtDate(s.date)}</td><td>${s.partyName}<br><small>${s.partyGstin || 'B2C'}</small></td><td>&#8377;${s.taxableTotal}</td><td>&#8377;${s.taxTotal}</td></tr>`).join('') || '<tr><td colspan="5">No Sales</td></tr>'}
      </table>
    `;
  },


  async exportGstr1Json() {
    const f = DB.activeFirm() || {};
    const sales = DB.firmTxns().filter(t => t.type === 'Sale');
    const b2b = sales.filter(t => t.partyGstin && t.partyGstin.length >= 10).map(s => ({
      ctin: s.partyGstin,
      inv: [{ inum: String(s.no), idt: s.date, val: Number(s.total || 0), txval: Number(s.taxableTotal || 0), tax: Number(s.taxTotal || 0), pos: s.partyState || '' }]
    }));
    const b2cs = sales.filter(t => !t.partyGstin || t.partyGstin.length < 10).map(s => ({
      inum: String(s.no), idt: s.date, sply_ty: 'INTRA', txval: Number(s.taxableTotal || 0), tax: Number(s.taxTotal || 0), val: Number(s.total || 0)
    }));
    const payload = { gstin: f.gstin || '', fp: DB.today().slice(5, 7) + DB.today().slice(0, 4), b2b, b2cs };
    const jsonStr = JSON.stringify(payload, null, 2);
    const fname = `GSTR1_${(f.name || 'Firm').replace(/\s+/g, '_')}_${DB.today()}.json`;
    if (window.SalabNative && typeof window.SalabNative.saveAndShareFile === 'function') {
      window.SalabNative.saveAndShareFile(fname, jsonStr, 'application/json');
      return;
    }

    // 1. Android / Capacitor Share Sheet (works inside APK)
    try {
      const file = new File([jsonStr], fname, { type: 'application/json' });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({ files: [file], title: fname, text: 'GSTR-1 JSON Export' });
        return;
      }
    } catch (e) {}

    // 2. Native File System Save Picker (Desktop/Modern Chrome)
    try {
      if (window.showSaveFilePicker) {
        const handle = await window.showSaveFilePicker({
          suggestedName: fname,
          types: [{ description: 'GSTR-1 JSON', accept: { 'application/json': ['.json'] } }]
        });
        const writable = await handle.createWritable();
        await writable.write(jsonStr);
        await writable.close();
        alert('GSTR-1 JSON save ho gaya: ' + fname);
        return;
      }
    } catch (e) {}

    // 3. Fallback: Blob download
    try {
      const blob = new Blob([jsonStr], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = fname;
      document.body.appendChild(a);
      a.click();
      setTimeout(() => { a.remove(); URL.revokeObjectURL(a.href); }, 500);
    } catch (e) {}

    // 4. Always show copyable modal fallback on Android WebView if share fails
    if (navigator.clipboard) {
      navigator.clipboard.writeText(jsonStr).then(() => alert('GSTR-1 JSON clipboard par copy ho gaya! (WhatsApp/Files me paste karke .json save kar sakte hain)')).catch(() => alert('GSTR-1 JSON ready hai.'));
    } else {
      alert('GSTR-1 JSON export complete.');
    }
  },

  renderGstr2() {
    const purch = DB.firmTxns().filter(t => t.type === 'Purchase');
    $('utilTitle').textContent = 'GSTR-2 Purchase & ITC';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Bill#</th><th>Date</th><th>Supplier</th><th>Taxable</th><th>ITC GST</th></tr>
      ${purch.map(p => `<tr><td>${p.no}</td><td>${DB.fmtDate(p.date)}</td><td>${p.partyName}</td><td>&#8377;${p.taxableTotal}</td><td>&#8377;${p.taxTotal}</td></tr>`).join('') || '<tr><td colspan="5">No Purchases</td></tr>'}
    </table>`;
  },

  renderGstr3b() {
    const txns = DB.firmTxns();
    const saleTax = txns.filter(t => t.type === 'Sale').reduce((s, t) => s + (t.taxTotal || 0), 0);
    const saleRetTax = txns.filter(t => t.type === 'Sale Return' || t.type === 'Credit Note').reduce((s, t) => s + (t.taxTotal || 0), 0);
    const netOutTax = saleTax - saleRetTax;
    const purchTax = txns.filter(t => t.type === 'Purchase').reduce((s, t) => s + (t.taxTotal || 0), 0);
    const purchRetTax = txns.filter(t => t.type === 'Purchase Return' || t.type === 'Debit Note').reduce((s, t) => s + (t.taxTotal || 0), 0);
    const netItcTax = purchTax - purchRetTax;
    $('utilTitle').textContent = 'GSTR-3B Tax Summary (Net of Returns)';
    $('utilBody').innerHTML = `
      <div class="row-item"><span>3.1 Outward Sales GST</span><b class="red">&#8377; ${saleTax.toFixed(2)}</b></div>
      <div class="row-item"><span>Less: Sale Return / Credit Note GST</span><b class="green">- &#8377; ${saleRetTax.toFixed(2)}</b></div>
      <div class="row-item" style="background:#fef2f2"><b>Net Outward GST Liability</b><b class="red">&#8377; ${netOutTax.toFixed(2)}</b></div>
      <div class="row-item"><span>4. Inward Purchase ITC</span><b class="green">&#8377; ${purchTax.toFixed(2)}</b></div>
      <div class="row-item"><span>Less: Purchase Return / Debit Note ITC</span><b class="red">- &#8377; ${purchRetTax.toFixed(2)}</b></div>
      <div class="row-item" style="background:#f0fdf4"><b>Net Eligible ITC</b><b class="green">&#8377; ${netItcTax.toFixed(2)}</b></div>
      <div class="row-item" style="background:#eff6ff"><b>Net GST Payable</b><b>&#8377; ${(netOutTax - netItcTax).toFixed(2)}</b></div>
    `;
  },

  renderGstr9() {
    const txns = DB.firmTxns();
    const saleTaxb = txns.filter(t => t.type === 'Sale').reduce((s, t) => s + (t.taxableTotal || 0), 0) - txns.filter(t => t.type === 'Sale Return' || t.type === 'Credit Note').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const saleTax = txns.filter(t => t.type === 'Sale').reduce((s, t) => s + (t.taxTotal || 0), 0) - txns.filter(t => t.type === 'Sale Return' || t.type === 'Credit Note').reduce((s, t) => s + (t.taxTotal || 0), 0);
    const purchTaxb = txns.filter(t => t.type === 'Purchase').reduce((s, t) => s + (t.taxableTotal || 0), 0) - txns.filter(t => t.type === 'Purchase Return' || t.type === 'Debit Note').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const purchTax = txns.filter(t => t.type === 'Purchase').reduce((s, t) => s + (t.taxTotal || 0), 0) - txns.filter(t => t.type === 'Purchase Return' || t.type === 'Debit Note').reduce((s, t) => s + (t.taxTotal || 0), 0);
    $('utilTitle').textContent = 'GSTR-9 Annual Summary (Net of Returns)';
    $('utilBody').innerHTML = `
      <div class="row-item"><span>Net Outward Taxable Turnover</span><b>&#8377; ${saleTaxb.toFixed(2)}</b></div>
      <div class="row-item"><span>Net Outward GST Collected</span><b>&#8377; ${saleTax.toFixed(2)}</b></div>
      <div class="row-item"><span>Net Inward Taxable Purchases</span><b>&#8377; ${purchTaxb.toFixed(2)}</b></div>
      <div class="row-item"><span>Net Annual ITC Claimed</span><b>&#8377; ${purchTax.toFixed(2)}</b></div>
    `;
  },

  renderHsnSummary() {
    const map = {};
    DB.firmTxns().filter(t => t.type === 'Sale').forEach(t => {
      (t.items || []).forEach(l => {
        const k = l.hsn || 'NA';
        if (!map[k]) map[k] = { hsn: k, qty: 0, taxable: 0, tax: 0, total: 0 };
        map[k].qty += l.qty; map[k].taxable += l.taxable; map[k].tax += l.tax; map[k].total += l.total;
      });
    });
    $('utilTitle').textContent = 'Sale Summary by HSN / SAC';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>HSN</th><th>Qty</th><th>Taxable</th><th>Tax</th><th>Total</th></tr>
      ${Object.values(map).map(h => `<tr><td>${h.hsn}</td><td>${h.qty}</td><td>&#8377;${h.taxable.toFixed(0)}</td><td>&#8377;${h.tax.toFixed(0)}</td><td>&#8377;${h.total}</td></tr>`).join('') || '<tr><td colspan="5">No HSN data</td></tr>'}
    </table>`;
  },

  renderTcsTds() {
    const txns = DB.firmTxns().filter(t => t.tcsTdsAmt > 0);
    const tcs = txns.filter(t => t.tcsTdsType === 'TCS').reduce((s, t) => s + t.tcsTdsAmt, 0);
    const tds = txns.filter(t => t.tcsTdsType === 'TDS').reduce((s, t) => s + t.tcsTdsAmt, 0);
    $('utilTitle').textContent = 'TCS & TDS Report';
    $('utilBody').innerHTML = `
      <div class="row-item"><span>Total TCS Collected / Receivable</span><b>&#8377; ${tcs.toFixed(2)}</b></div>
      <div class="row-item"><span>Total TDS Deducted / Payable</span><b>&#8377; ${tds.toFixed(2)}</b></div>
      <table class="tbl-rep">
        <tr><th>Date</th><th>Bill#</th><th>Party</th><th>Type</th><th>Amount</th></tr>
        ${txns.map(t => `<tr><td>${DB.fmtDate(t.date)}</td><td>${t.no}</td><td>${t.partyName}</td><td>${t.tcsTdsType} (${t.tcsTdsPct}%)</td><td>&#8377;${t.tcsTdsAmt}</td></tr>`).join('') || '<tr><td colspan="5">No TCS/TDS entries</td></tr>'}
      </table>
    `;
  },

  renderPnL() {
    $('utilTitle').textContent = 'Profit & Loss Statement';
    $('utilBody').innerHTML = `
      <div class="grid2" style="margin-bottom:8px">
        <div><label class="muted" style="font-size:10px">From Date</label><input class="inp" id="pnlFrom" type="date" onchange="Reports.calcPnLView()"></div>
        <div><label class="muted" style="font-size:10px">To Date</label><input class="inp" id="pnlTo" type="date" value="${DB.today()}" onchange="Reports.calcPnLView()"></div>
      </div>
      <div id="pnlResultBox"></div>
    `;
    this.calcPnLView();
  },

  calcPnLView() {
    const from = $('pnlFrom') ? $('pnlFrom').value : '';
    const to = $('pnlTo') ? $('pnlTo').value : '';
    const txns = DB.firmTxns().filter(t => (!from || t.date >= from) && (!to || t.date <= to));
    const sale = txns.filter(t => t.type === 'Sale').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const saleRet = txns.filter(t => t.type === 'SaleReturn').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const purch = txns.filter(t => t.type === 'Purchase').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const purchRet = txns.filter(t => t.type === 'PurchaseReturn').reduce((s, t) => s + (t.taxableTotal || 0), 0);
    const exp = txns.filter(t => t.type === 'Expense').reduce((s, t) => s + (t.total || 0), 0);
    const inc = txns.filter(t => t.type === 'OtherIncome').reduce((s, t) => s + (t.total || 0), 0);
    const payDisc = txns.filter(t => t.type === 'Payment-In').reduce((s, t) => s + (t.payDisc || 0), 0);
    const netProfit = +((sale - saleRet) + inc - (purch - purchRet) - exp - payDisc).toFixed(2);
    $('pnlResultBox').innerHTML = `
      <div class="row-item"><span>Net Sales (Excl. GST)</span><b class="green">&#8377; ${(sale - saleRet).toFixed(2)}</b></div>
      <div class="row-item"><span>Other Income</span><b class="green">&#8377; ${inc.toFixed(2)}</b></div>
      <div class="row-item"><span>Net Purchases (Excl. GST)</span><b>&#8377; ${(purch - purchRet).toFixed(2)}</b></div>
      <div class="row-item"><span>Expenses &amp; Payment Discounts</span><b class="orange">&#8377; ${(exp + payDisc).toFixed(2)}</b></div>
      <div class="row-item" style="background:${netProfit>=0?'#f0fdf4':'#fef2f2'}"><b>Net Profit / Loss</b><b class="${netProfit >= 0 ? 'green' : 'red'}">&#8377; ${netProfit}</b></div>
    `;
  },

  renderBillPnL() {
    const sales = DB.firmTxns().filter(t => t.type === 'Sale');
    $('utilTitle').textContent = 'Bill-Wise Profit Report';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Bill#</th><th>Date</th><th>Party</th><th>Sale Amt</th><th>Profit</th></tr>
      ${sales.map(s => `<tr><td>${s.no}</td><td>${DB.fmtDate(s.date)}</td><td>${s.partyName}</td><td>&#8377;${s.total}</td><td class="${(s.estProfit||0)>=0?'green':'red'}">&#8377;${s.estProfit || 0}</td></tr>`).join('') || '<tr><td colspan="5">No Sales</td></tr>'}
    </table>`;
  },

  renderPartyPnL() {
    const map = {};
    DB.firmTxns().filter(t => t.type === 'Sale').forEach(s => {
      if (!map[s.partyName]) map[s.partyName] = { party: s.partyName, sales: 0, profit: 0 };
      map[s.partyName].sales += s.total;
      map[s.partyName].profit += (s.estProfit || 0);
    });
    $('utilTitle').textContent = 'Party-Wise Profit & Loss';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Party</th><th>Total Sales</th><th>Net Profit</th></tr>
      ${Object.values(map).map(p => `<tr><td>${p.party}</td><td>&#8377;${p.sales.toFixed(0)}</td><td class="${p.profit>=0?'green':'red'}">&#8377;${p.profit.toFixed(0)}</td></tr>`).join('') || '<tr><td colspan="3">No Data</td></tr>'}
    </table>`;
  },

  renderItemPnL() {
    const map = {};
    DB.firmItems().forEach(i => { map[i.id] = { name: i.name, soldQty: 0, rev: 0, cost: i.purchRate || 0 }; });
    DB.firmTxns().filter(t => t.type === 'Sale').forEach(t => {
      (t.items || []).forEach(l => {
        if (!map[l.id]) map[l.id] = { name: l.name, soldQty: 0, rev: 0, cost: 0 };
        map[l.id].soldQty += l.qty * (l.convFactor || 1);
        map[l.id].rev += l.taxable;
      });
    });
    $('utilTitle').textContent = 'Item-Wise Profit & Loss';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Item</th><th>Sold</th><th>Revenue</th><th>Est. Profit</th></tr>
      ${Object.values(map).map(x => {
        const prof = +(x.rev - (x.soldQty * x.cost)).toFixed(0);
        return `<tr><td>${x.name}</td><td>${Number(x.soldQty.toFixed(2))}</td><td>&#8377;${x.rev.toFixed(0)}</td><td class="${prof>=0?'green':'red'}">&#8377;${prof}</td></tr>`;
      }).join('') || '<tr><td colspan="4">No items</td></tr>'}
    </table>`;
  },

  renderPartyByItems() {
    const rows = [];
    DB.firmTxns().filter(t => t.type === 'Sale' || t.type === 'Purchase').forEach(t => {
      (t.items || []).forEach(l => {
        rows.push({ party: t.partyName, type: t.type, item: l.name, qty: `${l.qty} ${l.unit}`, amt: l.total });
      });
    });
    $('utilTitle').textContent = 'Party Report by Items';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Party</th><th>Item</th><th>Qty</th><th>Amount</th></tr>
      ${rows.map(r => `<tr><td>${r.party}<br><small>${r.type}</small></td><td>${r.item}</td><td>${r.qty}</td><td>&#8377;${r.amt}</td></tr>`).join('') || '<tr><td colspan="4">No Data</td></tr>'}
    </table>`;
  },

  renderExpenseReports() {
    const exps = DB.firmTxns().filter(t => t.type === 'Expense');
    const catMap = {};
    exps.forEach(e => { catMap[e.cat] = (catMap[e.cat] || 0) + e.total; });
    $('utilTitle').textContent = 'Expense Category & Item Report';
    $('utilBody').innerHTML = `
      <b style="font-size:12px;color:var(--blue)">CATEGORY-WISE SUMMARY</b>
      <div style="margin:6px 0 10px">
        ${Object.entries(catMap).map(([c, v]) => `<div class="row-item"><span>${c}</span><b>&#8377;${v.toFixed(2)}</b></div>`).join('') || '<p class="muted">No expenses</p>'}
      </div>
      <b style="font-size:12px;color:var(--blue)">EXPENSE ITEM DETAILS (TAP TO EDIT/DELETE)</b>
      <table class="tbl-rep">
        <tr><th>Date</th><th>Category</th><th>Item / Note</th><th>Amount</th></tr>
        ${exps.map(e => `<tr onclick="Vouchers.editAnyTxn(${e.id})" style="cursor:pointer"><td>${DB.fmtDate(e.date)}</td><td>${e.cat}</td><td>${e.itemName || e.note || '-'}</td><td>&#8377;${e.total}</td></tr>`).join('') || '<tr><td colspan="4">No entries</td></tr>'}
      </table>
    `;
  },

  renderMfgReport() {
    const prods = DB.firmProds().slice().reverse();
    $('utilTitle').textContent = 'Manufacturing & Consumption Report';
    $('utilBody').innerHTML = prods.map(p => `
      <div class="row-item" style="display:block" onclick="Manufacturing.openProduceModal(null,null,${p.id})">
        <div style="display:flex;justify-content:space-between"><b>${p.fgName} (+${p.producedQty} ${p.fgUnit})</b><b class="green">&#8377;${p.totalCost}</b></div>
        <div class="row-sub">Date: ${DB.fmtDate(p.date)} | Unit Cost: &#8377;${p.unitCost} (Tap to Edit/Delete)</div>
        <div style="font-size:11px;margin-top:4px;color:#374151">Consumed: ${(p.consumed||[]).map(c=>`${c.name} (${c.qty})`).join(', ') || '-'}</div>
      </div>`).join('') || '<p class="muted">Abhi koi manufacturing entry nahi hai.</p>';
  },

  renderBalanceSheet() {
    const parties = DB.firmParties();
    const txns = DB.firmTxns();
    const recv = parties.reduce((s, p) => s + (p.bal > 0 ? p.bal : 0), 0);
    const payb = parties.reduce((s, p) => s + (p.bal < 0 ? Math.abs(p.bal) : 0), 0);
    // Variant-accurate Closing Stock Value
    const stockVal = DB.firmItems().reduce((s, i) => {
      if (i.variants && i.variants.length) {
        return s + i.variants.reduce((vs, v) => vs + ((Number(v.stock) || 0) * (v.purchRate !== undefined ? Number(v.purchRate) : (i.purchRate || i.saleRate || 0))), 0);
      }
      return s + ((Number(i.stock) || 0) * (i.purchRate || i.saleRate || 0));
    }, 0);
    // Auto-link Depreciation JV -> Fixed Assets
    const depJv = txns.filter(t => t.type === 'Journal' && t.drAcct === 'Depreciation' && t.crAcct === 'Fixed Assets').reduce((s, t) => s + (Number(t.total) || 0), 0);
    const rawAssets = DB.firmAssets().reduce((s, a) => s + (Number(a.value) || 0), 0);
    const assetsVal = Math.max(0, +(rawAssets - depJv).toFixed(2));
    // Auto-link Loan Principal JV -> Loans Payable
    const loanRepaidJv = txns.filter(t => t.type === 'Journal' && t.drAcct === 'Loan Payable').reduce((s, t) => s + (Number(t.total) || 0), 0);
    const rawLoans = DB.firmLoans().reduce((s, l) => s + (Number(l.balance) || 0), 0);
    const loanBal = Math.max(0, +(rawLoans - loanRepaidJv).toFixed(2));
    const cb = this.calcCashBank();
    const cashBank = +(cb.cash + cb.bankTotal).toFixed(2);
    const totAssets = +(recv + stockVal + assetsVal + cashBank).toFixed(2);
    const totLiab = +(payb + loanBal).toFixed(2);
    const equityVal = +(totAssets - totLiab).toFixed(2);
    $('utilTitle').textContent = 'Balance Sheet (Auto-Tallied)';
    $('utilBody').innerHTML = `
      <b style="font-size:12px;color:var(--blue)">ASSETS</b>
      <div class="row-item"><span>Sundry Debtors (Receivable)</span><b>&#8377;${DB.fmtNum(recv)}</b></div>
      <div class="row-item"><span>Closing Stock Value</span><b>&#8377;${DB.fmtNum(stockVal)}</b></div>
      <div class="row-item"><span>Cash &amp; All Bank Balances</span><b>&#8377;${DB.fmtNum(cashBank)}</b></div>
      <div class="row-item"><span>Fixed Assets ${depJv > 0 ? `<small class="muted">(Less Depr. &#8377;${DB.fmtNum(depJv)})</small>` : ''}</span><b>&#8377;${DB.fmtNum(assetsVal)}</b></div>
      <div class="row-item" style="background:#eff6ff"><b>Total Assets</b><b>&#8377;${DB.fmtNum(totAssets)}</b></div>
      <b style="font-size:12px;color:var(--orange);display:block;margin-top:10px">LIABILITIES &amp; CAPITAL</b>
      <div class="row-item"><span>Sundry Creditors (Payable)</span><b>&#8377;${DB.fmtNum(payb)}</b></div>
      <div class="row-item"><span>Active Business Loans ${loanRepaidJv > 0 ? `<small class="muted">(Less Paid &#8377;${DB.fmtNum(loanRepaidJv)})</small>` : ''}</span><b>&#8377;${DB.fmtNum(loanBal)}</b></div>
      <div class="row-item"><span>Opening Capital / Net Worth</span><b>&#8377;${DB.fmtNum(equityVal)}</b></div>
      <div class="row-item" style="background:#fff7ed"><b>Total Liabilities &amp; Capital</b><b>&#8377;${DB.fmtNum(totLiab + equityVal)}</b></div>
    `;
  },

  renderDayBook() {
    const txns = DB.firmTxns().slice().reverse();
    $('utilTitle').textContent = 'Day Book (Tap any row to Edit/Delete)';
    $('utilBody').innerHTML = `
      <button class="btn-pill-blue" style="margin-bottom:8px" onclick="DB.exportCsv('DayBook',[['Date','Type','No','Party','Amount'],...DB.firmTxns().map(t=>[t.date,t.type,t.no||'',t.partyName||t.cat,t.total])])">Export CSV</button>
      <table class="tbl-rep">
        <tr><th>Date</th><th>Type</th><th>Party / Particulars</th><th>Amount</th></tr>
        ${txns.map(t => `<tr style="cursor:pointer" onclick="${t.items ? `Vouchers.viewInvoice(${t.id})` : `Vouchers.editAnyTxn(${t.id})`}"><td>${DB.fmtDate(t.date)}</td><td>${t.type}</td><td>${t.partyName || t.cat}</td><td>&#8377;${t.total}</td></tr>`).join('') || '<tr><td colspan="4">No entries</td></tr>'}
      </table>`;
  },

  renderStockSummary() {
    const items = DB.firmItems();
    $('utilTitle').textContent = 'Stock Summary';
    $('utilBody').innerHTML = `<table class="tbl-rep">
      <tr><th>Item</th><th>Qty</th><th>Cost</th><th>Stock Value</th></tr>
      ${items.map(i => `<tr><td>${i.name}</td><td>${Number(i.stock.toFixed(3))} ${i.unit}</td><td>&#8377;${i.purchRate || i.saleRate}</td><td>&#8377;${DB.fmtNum(i.stock * (i.purchRate || i.saleRate))}</td></tr>`).join('') || '<tr><td colspan="4">No items</td></tr>'}
    </table>`;
  },

  renderLowStock() {
    const today = DB.today();
    const alerts = DB.firmItems().filter(i => i.type !== 'Service' && ((i.minStock > 0 && i.stock <= i.minStock) || (i.exp && i.exp <= today)));
    $('utilTitle').textContent = 'Low Stock & Expiry Alerts';
    $('utilBody').innerHTML = alerts.map(i => `
      <div class="row-item">
        <div><b>${i.name}</b><div class="row-sub">Min: ${i.minStock || 0} ${i.unit} ${i.exp ? '| Exp: ' + DB.fmtDate(i.exp) : ''}</div></div>
        <div class="row-amt red">${Number(i.stock.toFixed(2))} ${i.unit}</div>
      </div>`).join('') || '<p class="muted">Koi low-stock ya expiry alert nahi hai.</p>';
  },

  // FULL BANK ACCOUNTS + BANK STATEMENT + EDIT/DELETE BANK ENTRIES
  renderCashBank() {
    const cb = this.calcCashBank();
    const banks = DB.firmBanks();
    const bankTxns = DB.firmTxns().filter(t =>
      ['CashToBank','BankToCash','BankToBank','BankAdj'].includes(t.type) ||
      t.mode === 'Bank / UPI' || t.payStatus === 'bank' || t.payMode === 'Bank / UPI'
    ).slice().reverse();

    $('utilTitle').textContent = 'Bank Accounts, Cash & Transfers';
    $('utilBody').innerHTML = `
      <div class="grid2" style="margin-bottom:10px">
        <div class="card"><div class="card-lbl">Cash-in-Hand</div><div class="card-val green">&#8377;${DB.fmtNum(cb.cash)}</div></div>
        <div class="card"><div class="card-lbl">Total Bank Balance</div><div class="card-val">&#8377;${DB.fmtNum(cb.bankTotal)}</div></div>
      </div>
      <div style="display:flex;gap:6px;margin-bottom:10px">
        <input class="inp" id="newBankName" placeholder="Add Bank Account (e.g. HDFC Bank)" style="margin:0;flex:2">
        <input class="inp" id="newBankOpen" type="number" placeholder="Opening Bal" style="margin:0;flex:1">
        <button class="btn-pill-blue" onclick="Reports.addBank()">+ Add</button>
      </div>
      ${banks.map(b => `
        <div class="row-item" style="cursor:pointer" onclick="UI.openBankDetails(${b.id})">
          <div><b>${b.name}</b><div class="row-sub">A/C: ${b.ac || '-'} &bull; Opening: &#8377;${DB.fmtNum(b.opening || 0)}</div></div>
          <div style="text-align:right">
            <div class="row-amt green">&#8377;${DB.fmtNum(cb.bankMap[b.id] || 0)}</div>
            <button class="btn-pill-blue" style="font-size:10px;padding:2px 8px;margin-top:3px" onclick="event.stopPropagation(); Reports.editBankOpening(${b.id})">Edit Opening</button>
          </div>
        </div>`).join('')}

      <b style="font-size:12px;display:block;margin-top:8px;color:var(--blue)">DEPOSIT / WITHDRAW / BANK TRANSFER / ADJUST</b>
      <div class="grid2" style="margin-top:6px">
        <select class="inp" id="cbType" onchange="Reports.onCbTypeChange()">
          <option value="CashToBank">Cash to Bank Transfer (Deposit)</option>
          <option value="BankToCash">Bank to Cash Transfer (Withdraw)</option>
          <option value="BankToBank">Bank to Bank Transfer</option>
          <option value="BankAdj">Adjust Bank Balance (+/-)</option>
        </select>
        <input class="inp" id="cbAmt" type="number" step="any" placeholder="Amount (&#8377;)">
      </div>
      <div class="grid2">
        <select class="inp" id="cbBank1">${banks.map(b=>`<option value="${b.id}">${b.name}</option>`).join('')}</select>
        <select class="inp" id="cbBank2" style="display:none">${banks.map(b=>`<option value="${b.id}">${b.name}</option>`).join('')}</select>
      </div>
      <div class="grid2">
        <input class="inp" id="cbDate" type="date" value="${DB.today()}">
        <input class="inp" id="cbNote" placeholder="Note / Reference">
      </div>
      <button class="btn-full" onclick="Reports.saveContra()">Save Bank Entry</button>

      <b style="font-size:12px;display:block;margin:14px 0 6px;color:var(--muted)">BANK TRANSACTIONS (TAP ANY ENTRY TO EDIT OR DELETE)</b>
      ${bankTxns.map(t => `
        <div class="row-item" style="padding:9px 10px" onclick="${t.items ? `Vouchers.viewInvoice(${t.id})` : `Vouchers.editAnyTxn(${t.id})`}">
          <div>
            <b>${t.partyName || t.type}</b>
            <div class="row-sub">${DB.fmtDate(t.date)} ${t.note ? '&bull; ' + t.note : ''}</div>
          </div>
          <div>
            <div class="row-amt">&#8377; ${DB.fmtNum(t.total)}</div>
            <div class="row-tag" style="color:var(--blue)">Edit / Delete &rsaquo;</div>
          </div>
        </div>`).join('') || '<p class="row-sub">Abhi koi bank transaction nahi hai.</p>'}
    `;
  },

  openBankTxnEditor(t) {
    const banks = DB.firmBanks();
    UI.openModal('utilModal');
    $('utilTitle').textContent = 'Edit / Delete Bank Entry';
    $('utilBody').innerHTML = `
      <select class="inp" id="edCbType">
        <option value="CashToBank" ${t.type==='CashToBank'?'selected':''}>Cash to Bank Transfer</option>
        <option value="BankToCash" ${t.type==='BankToCash'?'selected':''}>Bank to Cash Transfer</option>
        <option value="BankToBank" ${t.type==='BankToBank'?'selected':''}>Bank to Bank Transfer</option>
        <option value="BankAdj" ${t.type==='BankAdj'?'selected':''}>Adjust Bank Balance (+/-)</option>
      </select>
      <div class="grid2">
        <input class="inp" id="edCbAmt" type="number" step="any" value="${t.total}" placeholder="Amount">
        <input class="inp" id="edCbDate" type="date" value="${t.date}">
      </div>
      <select class="inp" id="edCbBank">${banks.map(b=>`<option value="${b.id}" ${t.bankId===b.id?'selected':''}>${b.name}</option>`).join('')}</select>
      <input class="inp" id="edCbNote" value="${t.note || ''}" placeholder="Note / Description">
      <div style="display:flex;gap:8px">
        <button class="btn-full" style="background:var(--red)" onclick="Reports.deleteBankTxn(${t.id})">Delete Entry</button>
        <button class="btn-full" onclick="Reports.updateBankTxn(${t.id})">Update Entry</button>
      </div>
    `;
  },

  deleteBankTxn(id) {
    if (!confirm('Kya aap is bank transaction ko delete karna chahte hain? Bank balance automatically adjust ho jayega.')) return;
    DB.state.txns = DB.state.txns.filter(x => x.id !== id);
    DB.save();
    this.renderCashBank();
  },

  updateBankTxn(id) {
    const t = DB.firmTxns().find(x => x.id === id);
    if (!t) return;
    t.type = $('edCbType').value;
    t.partyName = t.type;
    t.total = Number($('edCbAmt').value) || 0;
    t.date = $('edCbDate').value || DB.today();
    t.bankId = Number($('edCbBank').value) || null;
    t.note = $('edCbNote').value.trim();
    DB.save();
    this.renderCashBank();
  },

  onCbTypeChange() {
    if ($('cbBank2')) $('cbBank2').style.display = $('cbType').value === 'BankToBank' ? 'block' : 'none';
  },

  editBankOpening(id) {
    const b = DB.firmBanks().find(x => x.id === id);
    if (!b) return;
    const val = prompt(`${b.name} ka naya Opening Balance enter karein:`, b.opening || 0);
    if (val === null) return;
    b.opening = Number(val) || 0;
    DB.save();
    this.renderCashBank();
  },

  addBank() {
    const name = $('newBankName').value.trim();
    if (!name) return alert('Bank name enter karein');
    DB.state.banks.push({
      id: Date.now(), firmId: DB.state.activeFirmId, name,
      ac: '', ifsc: '', opening: Number($('newBankOpen').value) || 0
    });
    DB.save();
    this.renderCashBank();
  },

  saveContra() {
    const amt = Number($('cbAmt').value) || 0;
    if (amt === 0) return alert('Valid amount daalein');
    const type = $('cbType').value;
    const b1 = Number($('cbBank1').value) || null;
    const b2 = Number($('cbBank2').value) || null;
    DB.state.txns.push({
      id: Date.now(), firmId: DB.state.activeFirmId, type,
      partyName: type, total: amt, date: ($('cbDate') && $('cbDate').value) || DB.today(), mode: 'Contra',
      bankId: b1, fromBankId: b1, toBankId: b2, note: $('cbNote').value.trim()
    });
    DB.save();
    this.renderCashBank();
  },

  renderCheques() {
    const cheques = DB.firmCheques().slice().reverse();
    $('utilTitle').textContent = 'Cheque Register';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <select class="inp" id="chqDir"><option value="Received">Cheque Received</option><option value="Issued">Cheque Issued</option></select>
        <input class="inp" id="chqNo" placeholder="Cheque No.">
      </div>
      <div class="grid2">
        <input class="inp" id="chqParty" placeholder="Party Name">
        <input class="inp" id="chqAmt" type="number" placeholder="Amount (&#8377;)">
      </div>
      <button class="btn-full" onclick="Reports.saveCheque()">Add Cheque</button>
      <div style="margin-top:10px">
        ${cheques.map(c => `
          <div class="row-item">
            <div><b>${c.partyName}</b><div class="row-sub">${c.dir} #${c.no} &bull; ${DB.fmtDate(c.date)}</div></div>
            <div>
              <div class="row-amt">&#8377;${c.amount}</div>
              <div style="display:flex;gap:4px;margin-top:3px">
                <select style="font-size:11px" onchange="Reports.updateChq(${c.id},this.value)">
                  <option ${c.status==='Open'?'selected':''}>Open</option>
                  <option ${c.status==='Cleared'?'selected':''}>Cleared</option>
                  <option ${c.status==='Bounced'?'selected':''}>Bounced</option>
                </select>
                <button style="background:#fee2e2;color:red;border:none;border-radius:4px;padding:1px 5px;font-size:11px" onclick="Reports.deleteChq(${c.id})">&times;</button>
              </div>
            </div>
          </div>`).join('') || '<p class="row-sub">No cheques recorded</p>'}
      </div>
    `;
  },

  saveCheque() {
    const partyName = $('chqParty').value.trim();
    const amount = Number($('chqAmt').value) || 0;
    if (!partyName || amount <= 0) return alert('Party aur valid amount daalein');
    DB.state.cheques.push({
      id: Date.now(), firmId: DB.state.activeFirmId,
      dir: $('chqDir').value, no: $('chqNo').value.trim() || 'CHQ',
      partyName, amount, date: DB.today(), status: 'Open'
    });
    DB.save();
    this.renderCheques();
  },

  updateChq(id, status) {
    const c = DB.firmCheques().find(x => x.id === id);
    if (c) c.status = status;
    DB.save();
  },

  deleteChq(id) {
    DB.state.cheques = DB.state.cheques.filter(x => x.id !== id);
    DB.save();
    this.renderCheques();
  },

  renderLoans() {
    const loans = DB.firmLoans();
    $('utilTitle').textContent = 'Loan Accounts & Statement';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <input class="inp" id="lnName" placeholder="Loan / Bank Name *">
        <input class="inp" id="lnAmt" type="number" placeholder="Principal Amount (&#8377;) *">
      </div>
      <div class="grid2">
        <input class="inp" id="lnRate" type="number" placeholder="Interest Rate % p.a.">
        <input class="inp" id="lnEmi" type="number" placeholder="Monthly EMI (&#8377;)">
      </div>
      <button class="btn-full" onclick="Reports.saveLoan()">Add Loan Account</button>
      <div style="margin-top:10px">
        ${loans.map(l => `
          <div class="row-item">
            <div><b>${l.name}</b><div class="row-sub">Principal: &#8377;${l.principal} | Rate: ${l.rate || 0}% | EMI: &#8377;${l.emi || 0}</div></div>
            <div>
              <div class="row-amt orange">&#8377;${DB.fmtNum(l.balance)}</div>
              <div style="display:flex;gap:4px;margin-top:4px">
                <button class="btn-pill-blue" onclick="Reports.payLoanEmi(${l.id})">Pay EMI</button>
                <button class="btn-pill-blue" style="background:#fee2e2;color:red" onclick="Reports.deleteLoan(${l.id})">&times;</button>
              </div>
            </div>
          </div>`).join('') || '<p class="row-sub">No active loans</p>'}
      </div>
    `;
  },

  saveLoan() {
    const name = $('lnName').value.trim();
    const amt = Number($('lnAmt').value) || 0;
    if (!name || amt <= 0) return alert('Loan name aur amount daalein');
    DB.state.loans.push({
      id: Date.now(), firmId: DB.state.activeFirmId, name,
      principal: amt, balance: amt, rate: Number($('lnRate').value) || 0, emi: Number($('lnEmi').value) || 0
    });
    DB.save();
    this.renderLoans();
  },

  payLoanEmi(id) {
    const l = DB.firmLoans().find(x => x.id === id);
    if (!l) return;
    const pay = Number(prompt('EMI Amount enter karein:', l.emi || 0)) || 0;
    if (pay <= 0) return;
    l.balance = Math.max(0, l.balance - pay);
    DB.save();
    this.renderLoans();
  },

  deleteLoan(id) {
    if (!confirm('Is loan account ko delete karein?')) return;
    DB.state.loans = DB.state.loans.filter(x => x.id !== id);
    DB.save();
    this.renderLoans();
  },

  renderAssets() {
    const assets = DB.firmAssets();
    $('utilTitle').textContent = 'Fixed Assets Register';
    $('utilBody').innerHTML = `
      <div class="grid2">
        <input class="inp" id="asName" placeholder="Asset Name (Machinery/Vehicle)">
        <input class="inp" id="asVal" type="number" placeholder="Current Value (&#8377;)">
      </div>
      <button class="btn-full" onclick="Reports.saveAsset()">Add Fixed Asset</button>
      <div style="margin-top:10px">
        ${assets.map(a => `<div class="row-item"><div><b>${a.name}</b><div class="row-sub">Added: ${DB.fmtDate(a.date)}</div></div><div><div class="row-amt">&#8377;${DB.fmtNum(a.value)}</div><button style="background:#fee2e2;color:red;border:none;border-radius:4px;padding:2px 6px;font-size:11px;margin-top:3px" onclick="Reports.deleteAsset(${a.id})">Delete</button></div></div>`).join('') || '<p class="row-sub">No fixed assets added</p>'}
      </div>
    `;
  },

  saveAsset() {
    const name = $('asName').value.trim();
    const value = Number($('asVal').value) || 0;
    if (!name || value <= 0) return alert('Asset name aur value daalein');
    DB.state.assets.push({ id: Date.now(), firmId: DB.state.activeFirmId, name, value, date: DB.today() });
    DB.save();
    this.renderAssets();
  },

  deleteAsset(id) {
    DB.state.assets = DB.state.assets.filter(x => x.id !== id);
    DB.save();
    this.renderAssets();
  },

  // --- JOURNAL VOUCHER (DOUBLE-ENTRY ADJUSTMENTS) ---
  openJournalModal() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    const jvs = DB.firmTxns().filter(t => t.type === 'Journal').slice().reverse();
    $('utilTitle').textContent = 'Journal Voucher (JV / Dr-Cr)';
    $('utilBody').innerHTML = `
      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:10px;padding:10px;margin-bottom:10px">
        <div class="grid2">
          <input class="inp" id="jvDate" type="date" value="${DB.today()}">
          <input class="inp" id="jvAmt" type="number" step="any" placeholder="Amount (&#8377;) *">
        </div>
        <div class="grid2">
          <div><label class="muted" style="font-size:10px">Debit Account (Dr)</label>
            <select class="inp" id="jvDr">
              <option value="Depreciation">Depreciation (Asset)</option>
              <option value="Drawings">Owner Drawings</option>
              <option value="Interest Expense">Loan Interest Expense</option>
              <option value="Bad Debts">Bad Debts Write-off</option>
              <option value="GST Output">GST Output Set-off</option>
              <option value="Cash">Cash</option>
              <option value="Bank">Bank</option>
              <option value="Capital">Capital Account</option>
            </select>
          </div>
          <div><label class="muted" style="font-size:10px">Credit Account (Cr)</label>
            <select class="inp" id="jvCr">
              <option value="Capital">Capital Account</option>
              <option value="Fixed Assets">Fixed Assets</option>
              <option value="GST Input">GST Input Credit (ITC)</option>
              <option value="Loan Payable">Loan Payable</option>
              <option value="Cash">Cash</option>
              <option value="Bank">Bank</option>
              <option value="Sundry Debtors">Sundry Debtors</option>
            </select>
          </div>
        </div>
        <input class="inp" id="jvNote" placeholder="Narration / Reason (e.g. FY Machine Depreciation)">
        <button class="btn-full" onclick="Reports.saveJournal()">Save Journal Entry</button>
      </div>
      <b style="font-size:12px;color:var(--muted)">RECENT JOURNAL ENTRIES</b>
      <div style="margin-top:6px;max-height:220px;overflow-y:auto">
        ${jvs.map(j => `
          <div class="row-item" style="padding:8px 10px">
            <div>
              <b>${j.drAcct} (Dr) &rarr; ${j.crAcct} (Cr)</b>
              <div class="row-sub">${DB.fmtDate(j.date)} ${j.note ? '&bull; ' + j.note : ''}</div>
            </div>
            <div style="text-align:right">
              <div class="row-amt">&#8377; ${DB.fmtNum(j.total)}</div>
              <button class="btn-pill-blue" style="font-size:10px;padding:2px 6px;background:#fee2e2;color:var(--red)" onclick="Reports.deleteJournal(${j.id})">Delete</button>
            </div>
          </div>`).join('') || '<p class="row-sub">Abhi koi Journal Voucher nahi hai.</p>'}
      </div>
    `;
  },

  saveJournal() {
    const dt = $('jvDate').value || DB.today();
    if (DB.isLockedDate(dt)) return alert(`Book Lock Active! ${DB.state.prefs.lockDate} ya usse pehle ki date locked hai.`);
    const amt = Number($('jvAmt').value) || 0;
    if (amt <= 0) return alert('Valid amount daalein');
    const drAcct = $('jvDr').value;
    const crAcct = $('jvCr').value;
    if (drAcct === crAcct) return alert('Debit aur Credit account alag-alag hone chahiye');
    const note = $('jvNote').value.trim();
    DB.state.txns.push({
      id: Date.now(),
      firmId: DB.state.activeFirmId,
      type: 'Journal',
      date: dt,
      total: amt,
      drAcct,
      crAcct,
      partyName: `${drAcct} / ${crAcct}`,
      note
    });
    DB.logAudit('JV_ADD', `Journal Dr:${drAcct} Cr:${crAcct} Rs.${amt}`);
    DB.save();
    this.openJournalModal();
  },

  deleteJournal(id) {
    const t = DB.firmTxns().find(x => x.id === id);
    if (!t) return;
    if (DB.isLockedDate(t.date)) return alert(`Book Lock Active! ${DB.state.prefs.lockDate} ya usse pehle ki entry delete nahi ho sakti.`);
    if (!confirm('Is Journal Entry ko delete karein?')) return;
    DB.logAudit('JV_DEL', `Journal Dr:${t.drAcct} Cr:${t.crAcct} Rs.${t.total} deleted`);
    DB.state.txns = DB.state.txns.filter(x => x.id !== id);
    DB.save();
    this.openJournalModal();
  },

  // --- AUDIT TRAIL & BOOK LOCK DATE ---
  openAuditAndLockModal() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    const curLock = (DB.state.prefs && DB.state.prefs.lockDate) || '';
    const logs = (DB.state.auditLog || []).filter(l => !l.firmId || l.firmId === DB.state.activeFirmId);
    $('utilTitle').textContent = 'Book Lock & Audit Trail';
    $('utilBody').innerHTML = `
      <div style="background:#fff7ed;border:1px solid #fed7aa;border-radius:10px;padding:10px;margin-bottom:10px">
        <b style="font-size:12.5px;color:#9a3412">Book Lock Date (GST Filing Safety)</b>
        <div class="muted" style="font-size:11px;margin:3px 0 6px">Is date ya isse pehle ki koi bhi entry edit ya delete nahi ho sakegi:</div>
        <div style="display:flex;gap:6px">
          <input class="inp" id="bookLockInp" type="date" value="${curLock}" style="margin:0;flex:1">
          <button class="btn-pill-blue" onclick="Reports.saveBookLock()">Set Lock</button>
          <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Reports.clearBookLock()">Clear</button>
        </div>
      </div>
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:4px"><b style="font-size:12px;color:var(--muted)">EDIT / DELETE AUDIT TRAIL (${logs.length})</b>${logs.length ? `<button class="btn-pill-blue" style="font-size:10px;padding:2px 8px;background:#fee2e2;color:var(--red)" onclick="Reports.clearAuditLogPermanent()">Permanent Clear All</button>` : ''}</div>
      <div style="margin-top:6px;max-height:260px;overflow-y:auto">
        ${logs.map(l => `
          <div style="border-bottom:1px solid var(--border);padding:7px 2px;font-size:11.5px">
            <span style="font-weight:700;color:${l.action.includes('DEL')?'var(--red)':'var(--blue)'}">[${l.action}]</span> ${l.details}
            <div style="display:flex;justify-content:space-between;align-items:center"><span class="muted" style="font-size:10px">${l.at}</span><button class="btn-pill-blue" style="font-size:9px;padding:1px 6px;background:#fee2e2;color:var(--red)" onclick="Reports.deleteAuditLogItem(${l.id || 0}, '${l.at}')">Perm Delete</button></div>
          </div>`).join('') || '<p class="row-sub">Abhi koi edit/delete log nahi hai.</p>'}
      </div>
    `;
  },

  saveBookLock() {
    DB.state.prefs.lockDate = $('bookLockInp').value || '';
    DB.logAudit('LOCK', `Book lock date set to ${DB.state.prefs.lockDate || 'NONE'}`);
    DB.save();
    alert('Book Lock Date updated!');
    this.openAuditAndLockModal();
  },

  clearBookLock() {
    DB.state.prefs.lockDate = '';
    DB.logAudit('LOCK', 'Book lock cleared');
    DB.save();
    this.openAuditAndLockModal();
  },

  deleteAuditLogItem(id, at) {
    if (!confirm('Is deleted log entry ko permanently delete karein?')) return;
    DB.state.auditLog = (DB.state.auditLog || []).filter(l => !((id && l.id === id) || (!id && l.at === at)));
    DB.save();
    this.openAuditAndLockModal();
  },

  clearAuditLogPermanent() {
    if (!confirm('Saare deleted/edit audit logs ko permanently clear karein?')) return;
    DB.state.auditLog = (DB.state.auditLog || []).filter(l => l.firmId && l.firmId !== DB.state.activeFirmId);
    DB.save();
    this.openAuditAndLockModal();
  },

  // --- ONE-TAP DEPRECIATION & LOAN EMI SPLIT ---
  openDeprEmiModal() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Depreciation & Loan EMI Split';
    $('utilBody').innerHTML = `
      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:10px;padding:10px;margin-bottom:10px">
        <b style="font-size:12.5px;color:var(--blue)">1. Apply Fixed Asset Depreciation</b>
        <div class="grid2" style="margin-top:6px">
          <input class="inp" id="depDate" type="date" value="${DB.today()}">
          <input class="inp" id="depAmt" type="number" step="any" placeholder="Depreciation Amt (&#8377;)">
        </div>
        <input class="inp" id="depNote" placeholder="Asset Name (e.g. Overlock Machine 15% FY)">
        <button class="btn-full" onclick="Reports.saveDepreciation()">Apply Depreciation (JV)</button>
      </div>
      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:10px;padding:10px">
        <b style="font-size:12.5px;color:var(--green)">2. Loan EMI Split (Principal + Interest)</b>
        <div class="grid2" style="margin-top:6px">
          <input class="inp" id="emiDate" type="date" value="${DB.today()}">
          <select class="inp" id="emiMode"><option value="Bank / UPI">Bank / UPI</option><option value="Cash">Cash</option></select>
        </div>
        <div class="grid2">
          <input class="inp" id="emiPrin" type="number" step="any" placeholder="Principal Amt (&#8377;)">
          <input class="inp" id="emiInt" type="number" step="any" placeholder="Interest Amt (&#8377;)">
        </div>
        <input class="inp" id="emiNote" placeholder="Loan / Bank Name (e.g. HDFC Business Loan)">
        <button class="btn-full" style="background:var(--green)" onclick="Reports.saveLoanEmiSplit()">Record EMI Split</button>
      </div>
    `;
  },

  saveDepreciation() {
    const dt = $('depDate').value || DB.today();
    if (DB.isLockedDate(dt)) return alert(`Book Lock Active! ${DB.state.prefs.lockDate} ya usse pehle ki date locked hai.`);
    const amt = Number($('depAmt').value) || 0;
    if (amt <= 0) return alert('Valid Depreciation amount daalein');
    const note = $('depNote').value.trim() || 'Fixed Asset Depreciation';
    DB.state.txns.push({
      id: Date.now(),
      firmId: DB.state.activeFirmId,
      type: 'Journal',
      date: dt,
      total: amt,
      drAcct: 'Depreciation',
      crAcct: 'Fixed Assets',
      partyName: 'Depreciation / Fixed Assets',
      note
    });
    DB.logAudit('JV_ADD', `Depreciation Rs.${amt} (${note})`);
    DB.save();
    alert('Depreciation JV entry save ho gayi!');
    this.openDeprEmiModal();
  },

  saveLoanEmiSplit() {
    const dt = $('emiDate').value || DB.today();
    if (DB.isLockedDate(dt)) return alert(`Book Lock Active! ${DB.state.prefs.lockDate} ya usse pehle ki date locked hai.`);
    const prin = Number($('emiPrin').value) || 0;
    const intr = Number($('emiInt').value) || 0;
    const mode = $('emiMode').value || 'Bank / UPI';
    const note = $('emiNote').value.trim() || 'Loan EMI';
    if (prin <= 0 && intr <= 0) return alert('Principal ya Interest amount daalein');
    if (prin > 0) {
      DB.state.txns.push({
        id: Date.now(),
        firmId: DB.state.activeFirmId,
        type: 'Journal',
        date: dt,
        total: prin,
        drAcct: 'Loan Payable',
        crAcct: mode === 'Cash' ? 'Cash' : 'Bank',
        partyName: 'Loan Principal Repayment',
        note: `${note} (Principal)`
      });
    }
    if (intr > 0) {
      DB.state.txns.push({
        id: Date.now() + 1,
        firmId: DB.state.activeFirmId,
        type: 'Expense',
        cat: 'Loan Interest',
        itemName: `${note} (Interest)`,
        partyName: 'Bank / Loan Interest',
        date: dt,
        total: intr,
        mode,
        note: `${note} (Interest)`
      });
    }
    DB.logAudit('EMI', `Loan EMI Principal:Rs.${prin} Interest:Rs.${intr} (${note})`);
    DB.save();
    alert('Loan EMI Split record ho gaya!');
    this.openDeprEmiModal();
  },
};

window.addEventListener('DOMContentLoaded', () => DB.init());
