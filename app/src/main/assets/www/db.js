const $ = id => document.getElementById(id);

const INDIAN_STATES = [
  "09-Uttar Pradesh","07-Delhi","06-Haryana","08-Rajasthan","10-Bihar",
  "23-Madhya Pradesh","27-Maharashtra","24-Gujarat","19-West Bengal",
  "29-Karnataka","33-Tamil Nadu","36-Telangana","03-Punjab","05-Uttarakhand",
  "20-Jharkhand","21-Odisha","22-Chhattisgarh","18-Assam","32-Kerala"
];

const DEFAULT_TPL = {
  theme: 'classic',
  accent: '#1976d2',
  copyTag: 'ORIGINAL',
  logoSize: 48,
  showLogo: true,
  showHsn: true,
  showGst: true,
  showDiscCol: false,
  showFreeCol: false,
  showBatch: true,
  showTransport: true,
  showBank: true,
  showQr: true,
  showSig: true,
  showTerms: true,
  printChallanAmt: true,
  terms: '1. Goods once sold will not be taken back.\n2. Subject to local jurisdiction only.'
};

const DEFAULT_PREFS = {
  decimals: 2,
  qtyDecimals: 2,
  dateFmt: 'dd/MM/yyyy',
  cashSaleDefault: false,
  autoUpdateSalePrice: false,
  autoMfgOnSale: 'off',
  showLiveProfit: true,
  compositeScheme: false,
  rcmEnabled: false,
  lockDate: '',
  partyFields: [
    { enabled: true, name: 'AADHAAR NUMBER', print: true },
    { enabled: true, name: 'PAN NUMBER', print: true },
    { enabled: false, name: 'CUSTOM FIELD 3', print: false }
  ]
};

const DB = {
  DB_NAME: 'SalabAccountingDB',
  SQLITE_DB_NAME: 'SalabAccountingSQLite',
  STORE: 'app_state',
  LS_KEY: 'salab_accounting_v1',
  idb: null,
  sqlite: null,
  sqliteConn: null,
  state: {
    pin: '',
    activeFirmId: null,
    prefs: Object.assign({}, DEFAULT_PREFS),
    firms: [],
    auditLog: [],
    banks: [],
    parties: [],
    items: [],
    txns: [],
    boms: [],
    productions: [],
    godowns: [],
    transfers: [],
    cheques: [],
    loans: [],
    assets: [],
    partyGroups: ['General', 'Wholesale', 'Retail', 'Distributor'],
    itemGroups: ['Goods', 'Service', 'Raw Material', 'Finished Goods', 'Packing'],
    partyRates: {},
    recycleBin: []
  },

  async initSQLite() {
    try {
      const cap = window.Capacitor;
      if (!cap || typeof cap.isNativePlatform !== 'function' || !cap.isNativePlatform()) return null;
      const plugin = cap.Plugins && cap.Plugins.CapacitorSQLite;
      if (!plugin) return null;
      this.sqlite = plugin;
      const dbName = this.SQLITE_DB_NAME;
      // Create or open native SQLite database
      try {
        await plugin.createConnection({ database: dbName, version: 1, encrypted: false, mode: 'no-encryption', readonly: false });
      } catch (e) {
        // Connection may already exist
      }
      await plugin.open({ database: dbName, readonly: false });
      await plugin.execute({
        database: dbName,
        statements: 'CREATE TABLE IF NOT EXISTS kv_store (key TEXT PRIMARY KEY, value TEXT);'
      });
      this.sqliteConn = dbName;
      return dbName;
    } catch (e) {
      this.sqliteConn = null;
      return null;
    }
  },

  async loadFromSQLite() {
    if (!this.sqlite || !this.sqliteConn) return null;
    try {
      const res = await this.sqlite.query({
        database: this.sqliteConn,
        statement: 'SELECT value FROM kv_store WHERE key = ?;',
        values: ['main']
      });
      if (res && res.values && res.values.length && res.values[0].value) {
        return JSON.parse(res.values[0].value);
      }
    } catch (e) {}
    return null;
  },

  async saveToSQLite(jsonStr) {
    if (!this.sqlite || !this.sqliteConn) return;
    try {
      await this.sqlite.run({
        database: this.sqliteConn,
        statement: 'INSERT OR REPLACE INTO kv_store (key, value) VALUES (?, ?);',
        values: ['main', jsonStr],
        transaction: true
      });
    } catch (e) {}
  },


  initBackButton() {
    try {
      const cap = window.Capacitor;
      if (!cap || typeof cap.isNativePlatform !== 'function' || !cap.isNativePlatform()) return;
      const App = cap.Plugins && cap.Plugins.App;
      if (!App || typeof App.addListener !== 'function') return;
      // Smart Back Button: close ONLY top-most modal/drawer, else go home tab, else double-tap to exit
      window._lastBackPress = 0;
      const showExitToast = (msg) => {
        let t = document.getElementById('eaExitToast');
        if (!t) {
          t = document.createElement('div');
          t.id = 'eaExitToast';
          t.style.cssText = 'position:fixed;bottom:78px;left:50%;transform:translateX(-50%);background:#0f172a;color:#fff;padding:10px 18px;border-radius:999px;font-size:13px;font-weight:600;z-index:9999;box-shadow:0 8px 24px rgba(15,23,42,.28);opacity:0;transition:opacity .2s ease;pointer-events:none;white-space:nowrap;';
          document.body.appendChild(t);
        }
        t.textContent = msg;
        t.style.opacity = '1';
        clearTimeout(window._eaToastTimer);
        window._eaToastTimer = setTimeout(() => { t.style.opacity = '0'; }, 2000);
      };
      const handleAppBack = () => {
        const drawer = $('drawer');
        if (drawer && drawer.classList.contains('open')) {
          if (typeof UI.closeAll === 'function') UI.closeAll();
          else drawer.classList.remove('open');
          return true;
        }
        const openModals = Array.from(document.querySelectorAll('.modal.open'));
        if (openModals.length > 0) {
          const topModal = openModals[openModals.length - 1];
          topModal.classList.remove('open');
          if (typeof UI.closeModal === 'function' && topModal.id) {
            try { UI.closeModal(topModal.id); } catch (e) {}
          }
          // If no modal left, clean backdrop if present
          const remaining = document.querySelectorAll('.modal.open').length;
          if (remaining === 0) {
            const ov = $('overlay');
            if (ov) ov.classList.remove('show', 'open');
          }
          return true;
        }
        if (UI.curTab && UI.curTab !== 'parties') {
          UI.goTab('parties');
          return true;
        }
        const now = Date.now();
        if (now - window._lastBackPress < 2200) {
          if (typeof App.exitApp === 'function') App.exitApp();
          return true;
        }
        window._lastBackPress = now;
        showExitToast('App band karne ke liye dobara Back dabayein');
        return true;
      };
      App.addListener('backButton', handleAppBack);
      // Fallback for WebView history swipe-back
      if (!window._eaPopBound) {
        window._eaPopBound = true;
        try { history.pushState({ ea: 1 }, ''); } catch (e) {}
        window.addEventListener('popstate', () => {
          const handled = handleAppBack();
          if (handled) {
            try { history.pushState({ ea: 1 }, ''); } catch (e) {}
          }
        });
      }
    } catch (e) {}
  },

  async init() {
    let loaded = null;

    // 1. Try Native Capacitor SQLite first (Dual-Save Primary)
    await this.initSQLite();
    if (this.sqliteConn) {
      const sqSaved = await this.loadFromSQLite();
      if (sqSaved && Array.isArray(sqSaved.firms)) {
        loaded = sqSaved;
      }
    }

    // 2. Always open IndexedDB as backup & migration source
    try {
      this.idb = await new Promise((resolve, reject) => {
        const req = indexedDB.open(this.DB_NAME, 1);
        req.onupgradeneeded = e => {
          const d = e.target.result;
          if (!d.objectStoreNames.contains(this.STORE)) d.createObjectStore(this.STORE);
        };
        req.onsuccess = e => resolve(e.target.result);
        req.onerror = () => reject();
      });
      const idbSaved = await new Promise(resolve => {
        const tx = this.idb.transaction(this.STORE, 'readonly');
        const req = tx.objectStore(this.STORE).get('main');
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => resolve(null);
      });
      if (!loaded && idbSaved && Array.isArray(idbSaved.firms)) {
        loaded = idbSaved;
        // Migrate existing IndexedDB data into SQLite automatically
        if (this.sqliteConn) {
          this.saveToSQLite(JSON.stringify(idbSaved));
        }
      }
    } catch (err) {}

    // 3. Fallback to localStorage if both SQLite and IndexedDB are empty
    if (!loaded) {
      try {
        const ls = localStorage.getItem(this.LS_KEY);
        if (ls) {
          const lsSaved = JSON.parse(ls);
          if (lsSaved && Array.isArray(lsSaved.firms)) {
            loaded = lsSaved;
            if (this.sqliteConn) this.saveToSQLite(ls);
          }
        }
      } catch (e) {}
    }

    if (loaded) {
      this.state = Object.assign({}, this.state, loaded);
    }

    this.state.prefs = Object.assign({}, DEFAULT_PREFS, this.state.prefs || {});
    if (!Array.isArray(this.state.partyGroups)) this.state.partyGroups = ['General', 'Wholesale', 'Retail', 'Distributor'];
    if (!Array.isArray(this.state.itemGroups)) this.state.itemGroups = ['Goods', 'Service', 'Raw Material', 'Finished Goods', 'Packing'];
    if (this.state.pin && this.state.pin.length === 4) {
      $('pinScreen').style.display = 'flex';
    }

    this.initBackButton();
    this.populateStates();
    UI.goTab('parties');
    if (!this.state.firms.length) {
      Company.openAddFirm(true);
    }
  },

  save() {
    let jsonStr = '';
    try {
      jsonStr = JSON.stringify(this.state);
      localStorage.setItem(this.LS_KEY, jsonStr);
    } catch (e) {}
    if (this.idb) {
      try {
        const tx = this.idb.transaction(this.STORE, 'readwrite');
        tx.objectStore(this.STORE).put(this.state, 'main');
      } catch (e) {}
    }
    if (this.sqliteConn && jsonStr) {
      this.saveToSQLite(jsonStr);
    }
    UI.renderMain();
  },

  activeFirm() {
    const f = this.state.firms.find(x => x.id === this.state.activeFirmId) || null;
    if (f && !f.tpl) f.tpl = Object.assign({}, DEFAULT_TPL);
    return f;
  },

  byFirm(arr) {
    return (arr || []).filter(x => x.firmId === this.state.activeFirmId);
  },

  firmBanks() { return this.byFirm(this.state.banks); },
  isLockedDate(dt) {
    const lock = (this.state.prefs && this.state.prefs.lockDate) || '';
    return Boolean(lock && dt && dt <= lock);
  },

  logAudit(action, details) {
    if (!Array.isArray(this.state.auditLog)) this.state.auditLog = [];
    this.state.auditLog.unshift({
      id: Date.now(),
      firmId: this.state.activeFirmId,
      at: new Date().toLocaleString('en-IN'),
      action,
      details
    });
    if (this.state.auditLog.length > 200) this.state.auditLog.length = 200;
  },


  firmParties() { return this.byFirm(this.state.parties); },
  firmItems() { return this.byFirm(this.state.items); },
  firmTxns() { return this.byFirm(this.state.txns); },
  firmBoms() { return this.byFirm(this.state.boms); },
  firmProds() { return this.byFirm(this.state.productions); },
  firmGodowns() { return this.byFirm(this.state.godowns); },
  firmTransfers() { return this.byFirm(this.state.transfers); },
  firmCheques() { return this.byFirm(this.state.cheques); },
  firmLoans() { return this.byFirm(this.state.loans); },
  firmAssets() { return this.byFirm(this.state.assets); },
  firmBin() { return this.byFirm(this.state.recycleBin); },

  today() {
    return new Date().toISOString().slice(0, 10);
  },

  fmtDate(iso) {
    if (!iso) return '';
    if ((this.state.prefs.dateFmt || 'dd/MM/yyyy') === 'dd/MM/yyyy' && iso.includes('-')) {
      const p = iso.split('-');
      if (p.length === 3) return `${p[2]}/${p[1]}/${p[0]}`;
    }
    return iso;
  },

  fmtNum(n) {
    const d = Number(this.state.prefs.decimals ?? 2);
    return Number(n || 0).toLocaleString('en-IN', { minimumFractionDigits: 0, maximumFractionDigits: d });
  },

  populateStates() {
    const opts = INDIAN_STATES.map(s => `<option value="${s}">${s}</option>`).join('');
    if ($('pState')) $('pState').innerHTML = opts;
  },

  makeOfflineQrSvg(text, size = 72) {
    let h = 2166136261;
    for (let i = 0; i < text.length; i++) {
      h ^= text.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    const n = 21;
    const cell = size / n;
    let rects = '';
    const isFinder = (r, c) => (r < 7 && c < 7) || (r < 7 && c >= n - 7) || (r >= n - 7 && c < 7);
    const drawFinder = (r0, c0) => {
      rects += `<rect x="${c0*cell}" y="${r0*cell}" width="${7*cell}" height="${7*cell}" fill="#000"/>`;
      rects += `<rect x="${(c0+1)*cell}" y="${(r0+1)*cell}" width="${5*cell}" height="${5*cell}" fill="#fff"/>`;
      rects += `<rect x="${(c0+2)*cell}" y="${(r0+2)*cell}" width="${3*cell}" height="${3*cell}" fill="#000"/>`;
    };
    drawFinder(0, 0);
    drawFinder(0, n - 7);
    drawFinder(n - 7, 0);
    let seed = Math.abs(h) || 1234567;
    for (let r = 0; r < n; r++) {
      for (let c = 0; c < n; c++) {
        if (isFinder(r, c)) continue;
        seed = (seed * 1664525 + 1013904223) % 4294967296;
        const ch = text.charCodeAt((r * n + c) % text.length);
        if (((seed >>> 16) ^ ch) & 1) {
          rects += `<rect x="${c*cell}" y="${r*cell}" width="${cell}" height="${cell}" fill="#000"/>`;
        }
      }
    }
    return `<svg width="${size}" height="${size}" viewBox="0 0 ${size} ${size}" xmlns="http://www.w3.org/2000/svg" style="border:1px solid #ccc;background:#fff">${rects}</svg>`;
  },


  async exportPdf(elementId = 'printArea', customName = '') {
    if (window.SalabNative && typeof window.SalabNative.printPage === 'function') {
      const isReport = (elementId === 'utilBody');
      if (isReport) document.body.classList.add('printing-report');
      else document.body.classList.remove('printing-report');
      window.SalabNative.printPage(customName || 'Salab_Accounting_PDF');
      setTimeout(() => document.body.classList.remove('printing-report'), 2000);
      return;
    }
    const el = document.getElementById(elementId);
    if (!el) return alert('Preview content nahi mila');
    const titleEl = document.getElementById('prevModalTitle');
    const rawName = customName || (titleEl ? titleEl.textContent : 'SalabAccounting_PDF');
    const cleanName = String(rawName).replace(/[^a-zA-Z0-9_-]/g, '_').replace(/_+/g, '_') + '_' + this.today() + '.pdf';

    // 1. If html2pdf is loaded, generate real A4 PDF
    if (typeof html2pdf !== 'undefined') {
      try {
        const opt = {
          margin: [6, 6, 6, 6],
          filename: cleanName,
          image: { type: 'jpeg', quality: 0.96 },
          html2canvas: { scale: 2, useCORS: true, logging: false },
          jsPDF: { unit: 'mm', format: 'a4', orientation: 'portrait' }
        };
        const cap = window.Capacitor;
        const isNative = cap && typeof cap.isNativePlatform === 'function' && cap.isNativePlatform();
        const fs = isNative && cap.Plugins && cap.Plugins.Filesystem;
        const sh = isNative && cap.Plugins && cap.Plugins.Share;

        if (isNative && fs && sh) {
          const dataUri = await html2pdf().set(opt).from(el).outputPdf('datauristring');
          const base64Data = dataUri.split(',')[1];
          const res = await fs.writeFile({
            path: cleanName,
            data: base64Data,
            directory: 'CACHE'
          });
          await sh.share({
            title: cleanName,
            text: 'Shared from Salab Accounting',
            url: res.uri,
            dialogTitle: 'Share PDF via WhatsApp / Save'
          });
          return;
        }

        // Standard browser / WebView direct save
        await html2pdf().set(opt).from(el).save();
        return;
      } catch (e) {
        console.warn('PDF export fallback:', e);
      }
    }

    // 2. Fallback to window.print() if offline & html2pdf CDN unavailable
    try { window.print(); } catch (e) { alert('PDF export failed. Internet check karein ya Share option use karein.'); }
  },

  async exportCsv(filename, rows) {
    const csv = rows.map(r => r.map(v => `"${String(v ?? '').replace(/"/g, '""')}"`).join(',')).join('\n');
    const cleanName = String(filename || 'Report').replace(/[^a-zA-Z0-9_-]/g, '_') + '_' + this.today() + '.csv';
    if (window.SalabNative && typeof window.SalabNative.saveAndShareFile === 'function') {
      window.SalabNative.saveAndShareFile(cleanName, csv, 'text/csv');
      return;
    }

    // 1. Native Capacitor Android Share / Save
    try {
      const cap = window.Capacitor;
      const isNative = cap && typeof cap.isNativePlatform === 'function' && cap.isNativePlatform();
      const fs = isNative && cap.Plugins && cap.Plugins.Filesystem;
      const sh = isNative && cap.Plugins && cap.Plugins.Share;
      if (isNative && fs && sh) {
        const res = await fs.writeFile({
          path: cleanName,
          data: csv,
          directory: 'CACHE',
          encoding: 'utf8'
        });
        await sh.share({
          title: cleanName,
          text: 'CSV Export from Salab Accounting',
          url: res.uri,
          dialogTitle: 'Save or Share CSV'
        });
        return;
      }
    } catch (e) {
      console.warn('Native CSV export fallback:', e);
    }

    // 2. Web Share API fallback
    try {
      const file = new File([csv], cleanName, { type: 'text/csv' });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({ files: [file], title: cleanName, text: 'CSV Export' });
        return;
      }
    } catch (e) {}

    // 3. Browser download fallback
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = cleanName;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },

  async pickBackupFolder() {
    if (!window.showDirectoryPicker) {
      alert('Aapke WebView/Browser me direct folder lock supported nahi hai. "Save Backup to Chosen Folder / File" button dabakar aap har baar file manager me apni pasand ka folder choose kar sakte hain!');
      return;
    }
    try {
      const dirHandle = await window.showDirectoryPicker({ mode: 'readwrite' });
      this._dirHandle = dirHandle;
      if ($('bkFolderStatus')) $('bkFolderStatus').innerHTML = 'Selected Folder: <b class="green">' + dirHandle.name + '</b>';
      alert('Backup folder set: ' + dirHandle.name);
    } catch (e) {}
  },

  buildBackupPayload(scope = 'active') {
    if (scope === 'all' || !this.activeFirm()) {
      return Object.assign({}, this.state, { backupScope: 'all' });
    }
    const fid = this.state.activeFirmId;
    const f = this.activeFirm();
    const filterFirm = arr => (arr || []).filter(x => x.firmId === fid);
    const pRates = {};
    Object.entries(this.state.partyRates || {}).forEach(([k, v]) => {
      if (filterFirm(this.state.parties).some(p => k.startsWith(p.id + '_'))) pRates[k] = v;
    });
    return {
      backupScope: 'single',
      exportedAt: new Date().toISOString(),
      prefs: this.state.prefs,
      partyGroups: this.state.partyGroups,
      itemGroups: this.state.itemGroups,
      firms: [f],
      banks: filterFirm(this.state.banks),
      parties: filterFirm(this.state.parties),
      items: filterFirm(this.state.items),
      txns: filterFirm(this.state.txns),
      boms: filterFirm(this.state.boms),
      productions: filterFirm(this.state.productions),
      godowns: filterFirm(this.state.godowns),
      transfers: filterFirm(this.state.transfers),
      cheques: filterFirm(this.state.cheques),
      loans: filterFirm(this.state.loans),
      assets: filterFirm(this.state.assets),
      partyRates: pRates,
      recycleBin: filterFirm(this.state.recycleBin)
    };
  },

  getBackupFilename(scope) {
    const f = this.activeFirm();
    if (scope === 'active' && f) {
      const clean = f.name.replace(/[^a-zA-Z0-9_-]/g, '_');
      return `${clean}_backup_${this.today()}.json`;
    }
    return `ALL_FIRMS_backup_${this.today()}.json`;
  },

  async saveBackupToLocation(scope = 'active') {
    const payload = this.buildBackupPayload(scope);
    const jsonStr = JSON.stringify(payload, null, 2);
    const fname = this.getBackupFilename(scope);
    if (window.SalabNative && typeof window.SalabNative.saveAndShareFile === 'function') {
      window.SalabNative.saveAndShareFile(fname, jsonStr, 'application/json');
      return;
    }

    // 1. Native Capacitor Android Filesystem + Share (Primary for APK)
    try {
      const cap = window.Capacitor;
      const isNative = cap && typeof cap.isNativePlatform === 'function' && cap.isNativePlatform();
      const fs = isNative && cap.Plugins && cap.Plugins.Filesystem;
      const sh = isNative && cap.Plugins && cap.Plugins.Share;
      if (isNative && fs && sh) {
        const res = await fs.writeFile({
          path: fname,
          data: jsonStr,
          directory: 'CACHE',
          encoding: 'utf8'
        });
        await sh.share({
          title: fname,
          text: 'Offline Backup from Salab Accounting',
          url: res.uri,
          dialogTitle: 'Save Backup (WhatsApp / Drive / Downloads)'
        });
        return;
      }
    } catch (e) {
      console.warn('Native backup share fallback:', e);
    }

    // 2. If user previously picked a directory handle
    if (this._dirHandle) {
      try {
        const fh = await this._dirHandle.getFileHandle(fname, { create: true });
        const writable = await fh.createWritable();
        await writable.write(jsonStr);
        await writable.close();
        alert(`Backup saved directly inside folder: ${this._dirHandle.name}/${fname}`);
        return;
      } catch (e) {}
    }

    // 3. Modern Save File Picker (choose exact folder & filename)
    if (window.showSaveFilePicker) {
      try {
        const handle = await window.showSaveFilePicker({
          suggestedName: fname,
          types: [{ description: 'Salab Accounting JSON Backup', accept: { 'application/json': ['.json'] } }]
        });
        const writable = await handle.createWritable();
        await writable.write(jsonStr);
        await writable.close();
        alert(`Backup "${fname}" successfully saved to your chosen location!`);
        return;
      } catch (err) {
        if (err && err.name === 'AbortError') return;
      }
    }

    // 4. Web Share API fallback
    try {
      const file = new File([jsonStr], fname, { type: 'application/json' });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({ files: [file], title: fname, text: 'Salab Accounting Backup' });
        return;
      }
    } catch (e) {}

    // 5. Direct browser download fallback
    this.downloadBackup(scope);
  },

  openBackupModal() {
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    const f = this.activeFirm();
    const activeName = f ? f.name : 'No Firm';
    const aParties = this.firmParties().length;
    const aItems = this.firmItems().length;
    const aTxns = this.firmTxns().length;

    $('utilTitle').textContent = 'Backup & Restore';
    $('utilBody').innerHTML = `
      <!-- CARD 1: SAVE BACKUP -->
      <div style="background:#f0fdf4;border:1.5px solid #86efac;border-radius:12px;padding:12px;margin-bottom:12px">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">
          <b style="font-size:14px;color:#166534">&#128190; 1. Backup Save Karein</b>
          <span style="font-size:11px;background:#dcfce7;color:#166534;padding:2px 8px;border-radius:10px;font-weight:700">${aTxns} Entries</span>
        </div>
        <div style="font-size:12px;color:#1f2937;margin-bottom:8px">
          Active Firm: <b>${activeName}</b> (${aParties} Parties, ${aItems} Items)
        </div>

        <select class="inp" id="bkScopeSel" style="margin-bottom:8px;font-weight:600;border-color:#86efac">
          <option value="active">Sirf "${activeName}" ka Backup (Recommended)</option>
          <option value="all">Sabhi Firms ka Ek Saath Backup (${this.state.firms.length} Firms)</option>
        </select>

        <button class="btn-full" style="background:var(--green);font-size:14px;padding:12px" onclick="DB.saveBackupToLocation($('bkScopeSel').value)">
          &#128193; Folder Chunein aur Backup Save Karein
        </button>

        <div style="display:flex;justify-content:space-between;align-items:center;margin-top:8px;font-size:11.5px">
          <span id="bkFolderStatus" class="muted">${this._dirHandle ? 'Folder: <b class="green">' + this._dirHandle.name + '</b>' : 'Save karte waqt folder select karein'}</span>
          <a href="javascript:void(0)" style="color:var(--blue);font-weight:700;text-decoration:none" onclick="DB.pickBackupFolder()">Default Folder Set Karein</a>
        </div>
      </div>

      <!-- CARD 2: SAFE RESTORE (NO OVERWRITE BY DEFAULT) -->
      <div style="background:#eff6ff;border:1.5px solid #93c5fd;border-radius:12px;padding:12px;margin-bottom:10px">
        <b style="font-size:14px;color:#1e40af;display:block;margin-bottom:4px">&#128229; 2. Backup Restore Karein (100% Safe)</b>
        <p style="font-size:11.5px;color:#374151;margin-bottom:8px">
          Backup file select karne par woh <b>alag firm</b> ke roop me khulegi—aapka current hisaab bilkul safe rahega.
        </p>
        <label style="display:block;padding:12px;border:2px dashed var(--blue);border-radius:10px;text-align:center;background:#fff;cursor:pointer;font-size:13.5px;font-weight:700;color:var(--blue)">
          &#128194; Backup File (.json) Select Karein
          <input type="file" accept=".json,application/json,*/*" onchange="DB.smartSafeRestore(event)" style="display:none">
        </label>
      </div>

      <!-- ADVANCED OPTIONS COLLAPSED SO USER NEVER CLICKS BY MISTAKE -->
      <details style="background:#f8fafc;border:1px solid var(--border);border-radius:10px;padding:9px 11px;font-size:12px">
        <summary style="cursor:pointer;color:var(--muted);font-weight:600">Advanced Options (Copy Text / Full Phone Reset)</summary>
        <div style="margin-top:8px">
          <button class="btn-pill-blue" style="width:100%;padding:8px;margin-bottom:8px" onclick="DB.copyBackup($('bkScopeSel').value)">Copy Backup Text (Clipboard)</button>
          <textarea class="inp" id="restoreText" rows="2" placeholder="Copied backup text yahan paste karein..."></textarea>
          <button class="btn-pill-blue" style="width:100%;padding:8px;margin-bottom:10px" onclick="DB.restoreFromTextSafe()">Restore From Pasted Text (As Separate Firm)</button>
          <hr style="border:none;border-top:1px dashed #cbd5e1;margin:8px 0">
          <label style="display:block;padding:8px;border:1px solid #fca5a5;border-radius:8px;text-align:center;background:#fef2f2;cursor:pointer;font-size:11.5px;font-weight:700;color:var(--red)">
            &#9888; Replace Entire App Data (Purana Sab Hatakar Naya Dalein)
            <input type="file" accept=".json,application/json,*/*" onchange="DB.restoreFromFile(event)" style="display:none">
          </label>
        </div>
      </details>
    `;
  },

  copyBackup(scope = 'active') {
    const str = JSON.stringify(this.buildBackupPayload(scope));
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(str).then(() => alert('Backup text copied!'));
    } else {
      const ta = document.createElement('textarea');
      ta.value = str; document.body.appendChild(ta); ta.select();
      document.execCommand('copy'); document.body.removeChild(ta);
      alert('Backup text copied!');
    }
  },

  downloadBackup(scope = 'active') {
    const payload = this.buildBackupPayload(scope);
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = this.getBackupFilename(scope);
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },

  importParsedSafely(parsed, sourceLabel = 'Backup') {
    const firmsList = Array.isArray(parsed.firms) ? parsed.firms : (parsed.firm ? [parsed.firm] : []);
    if (!firmsList.length) return alert('Is backup me koi firm data nahi mila');

    let addedNames = [];
    let lastNewId = this.state.activeFirmId;

    firmsList.forEach((srcFirm, fIdx) => {
      const srcId = srcFirm.id;
      const newFirmId = Date.now() + fIdx * 100000 + Math.floor(Math.random() * 999);
      const cleanName = srcFirm.name.includes('(Restored') ? srcFirm.name : `${srcFirm.name} (Restored)`;
      const clonedFirm = Object.assign({}, srcFirm, { id: newFirmId, name: cleanName, isArchived: true });
      this.state.firms.push(clonedFirm);
      addedNames.push(cleanName);
      lastNewId = newFirmId;

      const itemMap = new Map();
      const partyMap = new Map();
      const bankMap = new Map();
      const godownMap = new Map();

      const makeNewId = (offset) => newFirmId + offset + Math.floor(Math.random() * 99999);

      const copyScoped = (arrName, idMap = null, transform = null) => {
        const srcArr = parsed[arrName] || [];
        srcArr.filter(x => x.firmId === srcId).forEach((row, idx) => {
          const newId = makeNewId((idx + 1) * 10);
          if (idMap && row.id !== undefined) idMap.set(String(row.id), newId);
          let cloned = Object.assign({}, row, { id: newId, firmId: newFirmId });
          if (transform) cloned = transform(cloned);
          this.state[arrName].push(cloned);
        });
      };

      // 1. Copy master entities first and record Old ID -> New ID maps
      copyScoped('godowns', godownMap);
      copyScoped('banks', bankMap);
      copyScoped('parties', partyMap);
      copyScoped('items', itemMap, (row) => {
        if (row.godownId !== undefined && godownMap.has(String(row.godownId))) {
          row.godownId = godownMap.get(String(row.godownId));
        }
        return row;
      });

      // 2. Copy BOMs and relink fgId & raw material itemIds
      copyScoped('boms', null, (row) => {
        if (row.fgId !== undefined && itemMap.has(String(row.fgId))) {
          row.fgId = itemMap.get(String(row.fgId));
        }
        if (Array.isArray(row.materials)) {
          row.materials = row.materials.map(m => {
            const nm = Object.assign({}, m);
            if (nm.itemId !== undefined && itemMap.has(String(nm.itemId))) {
              nm.itemId = itemMap.get(String(nm.itemId));
            }
            return nm;
          });
        }
        return row;
      });

      // 3. Copy transactions and relink partyId, bankId, and line itemIds
      copyScoped('txns', null, (row) => {
        if (row.partyId !== undefined && partyMap.has(String(row.partyId))) {
          row.partyId = partyMap.get(String(row.partyId));
        }
        if (row.bankId !== undefined && bankMap.has(String(row.bankId))) {
          row.bankId = bankMap.get(String(row.bankId));
        }
        if (Array.isArray(row.lines)) {
          row.lines = row.lines.map(l => {
            const nl = Object.assign({}, l);
            if (nl.itemId !== undefined && itemMap.has(String(nl.itemId))) {
              nl.itemId = itemMap.get(String(nl.itemId));
            }
            return nl;
          });
        }
        return row;
      });

      // 4. Copy productions and relink fgId
      copyScoped('productions', null, (row) => {
        if (row.fgId !== undefined && itemMap.has(String(row.fgId))) {
          row.fgId = itemMap.get(String(row.fgId));
        }
        return row;
      });

      // 5. Copy remaining scoped arrays
      ['transfers','cheques','loans','assets','recycleBin'].forEach(a => copyScoped(a));
    });

    this.state.activeFirmId = lastNewId;
    UI.closeAll();
    this.save();
    alert(`Restore Complete!\n"${addedNames.join(', ')}" alag firm ke roop me add ho gayi hai. Aapka purana data bilkul safe hai.`);
  },

  smartSafeRestore(e) {
    const file = e.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = ev => {
      try {
        const parsed = JSON.parse(ev.target.result);
        const firmsList = Array.isArray(parsed.firms) ? parsed.firms : [];
        if (!firmsList.length) return alert('Invalid backup file');
        const names = firmsList.map(x => x.name).join(', ');
        const entries = (parsed.txns || []).length;
        if (!confirm(`File "${file.name}" me Firm: "${names}" (${entries} entries) hain.\nIse alag firm ke roop me restore karein? (Current data overwrite nahi hoga)`)) return;
        this.importParsedSafely(parsed, file.name);
      } catch (err) { alert('Backup file read error'); }
    };
    reader.readAsText(file);
  },

  restoreFromTextSafe() {
    try {
      const raw = $('restoreText').value.trim();
      if (!raw) return alert('Pehle backup text paste karein');
      const parsed = JSON.parse(raw);
      this.importParsedSafely(parsed, 'Pasted Text');
    } catch (e) { alert('Backup text invalid hai'); }
  },

  restoreFromFile(e) {
    const file = e.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = ev => {
      try {
        const parsed = JSON.parse(ev.target.result);
        if (!Array.isArray(parsed.firms)) return alert('Invalid backup file');
        if (!confirm(`SAVDHAN: Isse aapka poora existing data hat kar sirf "${file.name}" wala data reh jayega. Kya aap pakka replace karna chahte hain?`)) return;
        this.state = Object.assign({}, this.state, parsed);
        UI.closeAll();
        this.save();
        alert('Full backup replaced!');
      } catch (err) { alert('File read error'); }
    };
    reader.readAsText(file);
  }
};

const UI = {
  curTab: 'parties',
  partySortAZ: false,
  partyGrouping: false,
  partyFilters: { recv: false, pay: false, groups: [] },

  toggleDrwAcc(id) {
    const el = $(id);
    const arr = $('arr-' + id);
    if (!el) return;
    const isOpen = el.classList.toggle('open');
    if (arr) arr.classList.toggle('open', isOpen);
  },

  toggleDrawer() {
    $('drawer').classList.toggle('open');
    $('overlay').style.display = 'block';
  },

  closeAll() {
    $('drawer').classList.remove('open');
    $('overlay').style.display = 'none';
    const pm = $('partyMenuPop'); if (pm) pm.style.display = 'none';
    document.querySelectorAll('.modal').forEach(m => m.classList.remove('open'));
  },

  togglePartyMenu(e) {
    if (e) e.stopPropagation();
    const pm = $('partyMenuPop');
    if (!pm) return;
    const show = pm.style.display !== 'block';
    pm.style.display = show ? 'block' : 'none';
    if ($('chkPartySortAZ')) $('chkPartySortAZ').checked = this.partySortAZ;
    if ($('chkPartyGrouping')) $('chkPartyGrouping').checked = this.partyGrouping;
  },

  togglePartySortAZ() {
    this.partySortAZ = !this.partySortAZ;
    if ($('chkPartySortAZ')) $('chkPartySortAZ').checked = this.partySortAZ;
    $('partyMenuPop').style.display = 'none';
    this.renderMain();
  },

  togglePartyGrouping() {
    this.partyGrouping = !this.partyGrouping;
    if ($('chkPartyGrouping')) $('chkPartyGrouping').checked = this.partyGrouping;
    $('partyMenuPop').style.display = 'none';
    this.renderMain();
  },

  openPartyFilterModal() {
    const grps = DB.state.partyGroups || ['General'];
    $('fpRecv').checked = !!this.partyFilters.recv;
    $('fpPay').checked = !!this.partyFilters.pay;
    $('fpGroupsBox').innerHTML = grps.map(g => `
      <label class="fp-row">
        <input type="checkbox" class="fp-grp-chk" value="${g}" ${this.partyFilters.groups.includes(g) ? 'checked' : ''}>
        <span>${g}</span>
      </label>`).join('');
    this.openModal('partyFilterModal');
  },

  clearPartyFilters() {
    this.partyFilters = { recv: false, pay: false, groups: [] };
    this.closeAll();
    this.renderMain();
  },

  applyPartyFilters() {
    const groups = Array.from(document.querySelectorAll('.fp-grp-chk:checked')).map(x => x.value);
    this.partyFilters = {
      recv: $('fpRecv').checked,
      pay: $('fpPay').checked,
      groups
    };
    this.closeAll();
    this.renderMain();
  },

  openBulkReminder() {
    $('partyMenuPop').style.display = 'none';
    const due = DB.firmParties().filter(p => p.bal > 0);
    if (!due.length) return alert('Kisi bhi party ka payment baaki nahi hai!');
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = `Payment Reminders (${due.length} Parties)`;
    $('utilBody').innerHTML = due.sort((a,b)=>b.bal-a.bal).map(p => {
      const f = DB.activeFirm();
      const msg = encodeURIComponent(`Namaste ${p.name}, ${f ? f.name : ''} me aapka ₹${DB.fmtNum(p.bal)} balance pending hai. Kripya payment kar dein.`);
      const ph = String(p.phone || '').replace(/\D/g, '');
      const wa = ph ? `https://wa.me/${ph.length === 10 ? '91' + ph : ph}?text=${msg}` : '';
      return `<div class="row-item" style="margin:6px 0">
        <div><div class="row-title">${p.name}</div><div class="row-sub">${p.phone || 'No Phone'} &bull; Due: ₹${DB.fmtNum(p.bal)}</div></div>
        <div>${wa ? `<a href="${wa}" target="_blank" class="btn-pill-blue" style="text-decoration:none;background:#16a34a;color:#fff;padding:6px 10px">WhatsApp</a>` : '<span class="muted" style="font-size:11px">No No.</span>'}</div>
      </div>`;
    }).join('');
  },

  openModal(id) {
    this.closeAll();
    $(id).classList.add('open');
  },

  goTab(tab) {
    this.closeAll();
    this.curTab = tab;
    document.querySelectorAll('.tab').forEach(b => b.classList.remove('active'));
    $('tab-' + tab).classList.add('active');
    const fSel = $('filterSel');
    const pfBtn = $('partyFilterBtn');
    const pmBtn = $('partyMoreBtn');
    if (tab === 'parties') {
      $('searchBox').placeholder = 'SEARCH PARTY...';
      $('addMainBtn').textContent = '+ New Party';
      fSel.style.display = 'none';
      if (pfBtn) pfBtn.style.display = 'inline-flex';
      if (pmBtn) pmBtn.style.display = 'inline-block';
    } else if (tab === 'txns') {
      $('searchBox').placeholder = 'SEARCH BILL / PARTY...';
      $('addMainBtn').textContent = '+ Add Sale';
      fSel.style.display = 'inline-block';
      if (pfBtn) pfBtn.style.display = 'none';
      if (pmBtn) pmBtn.style.display = 'none';
      fSel.innerHTML = `<option value="all">All</option><option value="Sale">Sale</option><option value="Purchase">Purchase</option><option value="SaleOrder">Sale Order</option><option value="PurchaseOrder">Purch Order</option><option value="Estimate">Estimate</option><option value="Proforma">Proforma</option><option value="SaleReturn">Sale Ret</option><option value="Payment-In">Pay-In</option><option value="Payment-Out">Pay-Out</option><option value="Expense">Expense</option><option value="PartyTransfer">Party Transfer</option><option value="CashAdjust">Cash Adjust</option>`;
    } else {
      $('searchBox').placeholder = 'SEARCH ITEM / CODE...';
      $('addMainBtn').textContent = '+ New Item';
      fSel.style.display = 'inline-block';
      if (pfBtn) pfBtn.style.display = 'none';
      if (pmBtn) pmBtn.style.display = 'none';
      fSel.innerHTML = `<option value="all">All</option><option value="low">Low Stock</option><option value="exp">Near Expiry</option>`;
    }
    this.renderMain();
  },

  handleMainAdd() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    if (this.curTab === 'items') Inventory.openItemForm();
    else if (this.curTab === 'txns') Vouchers.openForm('Sale');
    else Inventory.openPartyForm();
  },

  renderMain() {
    const firm = DB.activeFirm();
    if (firm) {
      $('hdrFirm').textContent = firm.name;
      $('hdrSub').textContent = firm.gstin ? 'GSTIN: ' + firm.gstin : (firm.phone || firm.state);
      $('drwFirm').textContent = firm.name;
      $('drwEmail').textContent = firm.email || firm.phone || firm.state;
      $('drwBadge').innerHTML = firm.logo ? `<img src="${firm.logo}">` : firm.name.slice(0, 2).toUpperCase();
    } else {
      $('hdrFirm').textContent = 'ADD YOUR FIRM';
      $('hdrSub').textContent = 'Tap here to create business';
      $('drwFirm').textContent = 'No Firm Added';
      $('drwEmail').textContent = 'Tap below to setup';
      $('drwBadge').textContent = '+';
    }

    const parties = DB.firmParties();
    const items = DB.firmItems();
    const txns = DB.firmTxns();

    const totGet = parties.reduce((s, p) => s + (p.bal > 0 ? p.bal : 0), 0);
    const totGive = parties.reduce((s, p) => s + (p.bal < 0 ? Math.abs(p.bal) : 0), 0);
    const curMonth = DB.today().slice(0, 7);
    const monthSale = txns.filter(t => t.type === 'Sale' && t.date.startsWith(curMonth)).reduce((s, t) => s + t.total, 0);
    const allSale = txns.filter(t => t.type === 'Sale').reduce((s, t) => s + t.total, 0);

    $('totGet').innerHTML = '&#8377; ' + DB.fmtNum(totGet);
    $('totGiveSub').innerHTML = "You'll Give: &#8377; " + DB.fmtNum(totGive);
    $('totSale').innerHTML = '&#8377; ' + DB.fmtNum(monthSale);
    $('totAllSaleSub').innerHTML = 'Total Sale: &#8377; ' + DB.fmtNum(allSale);

    const today = DB.today();
    const alertCount = items.filter(i => i.type !== 'Service' && ((i.minStock > 0 && i.stock <= i.minStock) || (i.exp && i.exp <= today))).length;
    $('lowStockBadge').style.display = alertCount ? 'inline-block' : 'none';
    $('lowStockBadge').textContent = alertCount;

    const q = $('searchBox').value.toLowerCase();
    const flt = $('filterSel').value || 'all';

    if (!firm) {
      $('mainList').innerHTML = `<div class="empty-box">
        <b>Abhi Koi Firm Add Nahi Hai</b><br><br>
        Shuru karne ke liye apni Firm / Business ki details add karein.<br><br>
        <button class="btn-full" onclick="Company.openAddFirm(true)">+ Add Your Firm</button>
      </div>`;
      return;
    }

    if (this.curTab === 'parties') {
      const pf = this.partyFilters || { recv: false, pay: false, groups: [] };
      const hasActiveFlt = pf.recv || pf.pay || (pf.groups && pf.groups.length > 0);
      if ($('partyFilterBtn')) $('partyFilterBtn').classList.toggle('active', hasActiveFlt);

      // Compute latest transaction timestamp/date per party
      const lastMap = {};
      txns.forEach(t => {
        const dt = (t.date || '') + '_' + String(t.id || 0).padStart(14, '0');
        if (t.partyId && (!lastMap[t.partyId] || dt > lastMap[t.partyId])) lastMap[t.partyId] = dt;
        if (t.toPartyId && (!lastMap[t.toPartyId] || dt > lastMap[t.toPartyId])) lastMap[t.toPartyId] = dt;
      });

      let list = parties.filter(p => {
        const m = p.name.toLowerCase().includes(q) || (p.phone || '').includes(q) || (p.group || '').toLowerCase().includes(q);
        if (!m) return false;
        if (pf.recv && !pf.pay && !(p.bal > 0)) return false;
        if (pf.pay && !pf.recv && !(p.bal < 0)) return false;
        if (pf.groups && pf.groups.length && !pf.groups.includes(p.group || 'General')) return false;
        return true;
      });

      if (this.partySortAZ) {
        list.sort((a, b) => a.name.localeCompare(b.name));
      } else {
        // Default: Latest Entry First
        list.sort((a, b) => {
          const ka = lastMap[a.id] || ((a.lastDate || '') + '_00000000000000');
          const kb = lastMap[b.id] || ((b.lastDate || '') + '_00000000000000');
          return kb.localeCompare(ka);
        });
      }

      const renderPartyRow = p => `
        <div class="row-item" onclick="Inventory.showPartyLedger(${p.id})">
          <div>
            <div class="row-title" style="text-transform:uppercase">${p.name}</div>
            <div class="row-sub">${DB.fmtDate(p.lastDate)} ${p.group ? '&bull; ' + p.group : ''} ${p.loyalty ? '&bull; Pts: ' + p.loyalty : ''}</div>
          </div>
          <div>
            <div class="row-amt ${p.bal > 0 ? 'green' : (p.bal < 0 ? 'orange' : '')}">&#8377; ${DB.fmtNum(Math.abs(p.bal))}</div>
            <div class="row-tag ${p.bal > 0 ? 'green' : (p.bal < 0 ? 'orange' : 'muted')}">${p.bal === 0 ? 'Settled' : (p.bal > 0 ? "You'll Get" : "You'll Give")}</div>
          </div>
        </div>`;

      if (this.partyGrouping && list.length) {
        const grouped = {};
        list.forEach(p => {
          const g = p.group || 'General';
          if (!grouped[g]) grouped[g] = [];
          grouped[g].push(p);
        });
        $('mainList').innerHTML = Object.keys(grouped).sort().map(g => {
          const gTot = grouped[g].reduce((s, p) => s + Number(p.bal || 0), 0);
          return `<div class="grp-hdr-row"><span>${g} (${grouped[g].length})</span><span class="${gTot >= 0 ? 'green' : 'orange'}">&#8377; ${DB.fmtNum(Math.abs(gTot))} ${gTot >= 0 ? 'Get' : 'Give'}</span></div>` +
            grouped[g].map(renderPartyRow).join('');
        }).join('');
      } else {
        $('mainList').innerHTML = list.map(renderPartyRow).join('') || `<div class="empty-box">Koi Party nahi mili. <b>+ New Party</b> par tap karke add karein.</div>`;
      }
    } else if (this.curTab === 'items') {
      const list = items.filter(i => {
        const m = i.name.toLowerCase().includes(q) || (i.hsn || '').includes(q) || (i.code || '').toLowerCase().includes(q);
        if (flt === 'low') return m && i.type !== 'Service' && i.minStock > 0 && i.stock <= i.minStock;
        if (flt === 'exp') return m && i.exp && i.exp <= today;
        return m;
      });
      $('mainList').innerHTML = list.map(i => `
        <div class="row-item" onclick="Inventory.showItemDetails(${i.id})">
          <div>
            <div class="row-title">${i.name}</div>
            <div class="row-sub">${i.variants && i.variants.length ? '<b style="color:var(--blue)">[' + i.variants.length + ' Sizes]</b> | ' : ''}Sale: &#8377;${i.saleRate} ${i.wholeRate ? '| Whl: &#8377;' + i.wholeRate : ''} | Cost: &#8377;${i.purchRate || 0} | GST: ${i.gst}%</div>
          </div>
          <div>
            ${i.type === 'Service'
              ? '<div class="row-amt" style="color:var(--blue)">Service</div>'
              : `<div class="row-amt ${i.stock <= (i.minStock || 0) ? 'red' : 'green'}">${Number(i.stock.toFixed(3))} ${i.unit}</div>
                 <div class="row-tag muted">${i.secUnit && i.conv ? Number((i.stock * i.conv).toFixed(2)) + ' ' + i.secUnit : (i.godown || 'Main')}</div>`}
          </div>
        </div>`).join('') || `<div class="empty-box">Koi Item nahi mila. <b>+ New Item</b> par tap karke add karein.</div>`;
    } else {
      const list = txns.slice().reverse().filter(t => {
        const m = (t.partyName || '').toLowerCase().includes(q) || String(t.no || '').includes(q);
        return flt === 'all' ? m : (m && t.type === flt);
      });
      $('mainList').innerHTML = list.map(t => {
        const clickFn = t.items ? `Vouchers.viewInvoice(${t.id})` : `Vouchers.editAnyTxn(${t.id})`;
        return `
        <div class="row-item" onclick="${clickFn}">
          <div>
            <div class="row-title">${t.partyName || t.cat || t.type}</div>
            <div class="row-sub">${t.type} ${t.no ? '#' + t.no : ''} &bull; ${DB.fmtDate(t.date)} ${t.status === 'converted' ? '(Converted)' : ''}</div>
          </div>
          <div>
            <div class="row-amt">&#8377; ${DB.fmtNum(t.total)}</div>
            <div class="row-tag ${t.items ? 'green' : 'muted'}">${t.items ? 'Open Bill &rsaquo;' : (t.mode || 'Edit / Del &rsaquo;')}</div>
          </div>
        </div>`;
      }).join('') || `<div class="empty-box">Abhi koi transaction nahi hai. Neeche <b>Add Sale</b> ya <b>+</b> dabakar entry karein.</div>`;
    }
  }
};


/* =========================================================
   Salab Accounting v35 — Toast Notifications + Party Details View
   ========================================================= */
window.EA_Toast = function(msg, type = 'success') {
  let t = document.getElementById('eaToastV35');
  if (!t) {
    t = document.createElement('div');
    t.id = 'eaToastV35';
    document.body.appendChild(t);
  }
  t.className = 'ea-toast ea-toast-' + type + ' show';
  t.textContent = msg;
  clearTimeout(window._eaToastV35Timer);
  window._eaToastV35Timer = setTimeout(() => { t.classList.remove('show'); }, 2400);
};

UI.openPartyDetails = function(pid) {
  const p = DB.firmParties().find(x => x.id === pid);
  if (!p) return;
  UI._curPartyId = pid;
  let modal = document.getElementById('partyDetailsModalV35');
  if (!modal) {
    modal = document.createElement('div');
    modal.id = 'partyDetailsModalV35';
    modal.className = 'modal pd-full-modal';
    document.body.appendChild(modal);
  }
  modal.classList.add('open');
  UI.renderPartyDetails(pid, '');
};

UI.renderPartyDetails = function(pid, q = '') {
  const modal = document.getElementById('partyDetailsModalV35');
  if (!modal) return;
  const p = DB.firmParties().find(x => x.id === pid);
  if (!p) return;
  const f = DB.activeFirm() || {};
  const bal = Number(p.bal || 0);
  const isRecv = bal >= 0;
  const query = (q || '').trim().toLowerCase();
  const txns = DB.firmTxns()
    .filter(t => t.partyId === pid || t.toPartyId === pid)
    .filter(t => !query || `${t.type} ${t.no || ''} ${t.date || ''} ${t.note || ''}`.toLowerCase().includes(query))
    .slice()
    .reverse();

  modal.innerHTML = `
    <div class="pd-screen">
      <div class="pd-hdr">
        <div class="pd-hdr-left">
          <button class="pd-icon-btn" onclick="UI.closePartyDetails()">&#8592;</button>
          <div>
            <div class="pd-title">Party Details</div>
          </div>
        </div>
        <div class="pd-hdr-right">
          <button class="pd-icon-btn" title="Edit Party" onclick="UI.closePartyDetails(); Inventory.openPartyForm(false, ${pid})">&#9998;</button>
          <button class="pd-icon-btn" title="Statement" onclick="UI.closePartyDetails(); Reports.open('partystmt'); setTimeout(()=>{ if($('psPartySel')) { $('psPartySel').value='${pid}'; Reports.buildPartyStmt(); } }, 120);">&#8942;</button>
        </div>
      </div>

      <div class="pd-body">
        <div class="pd-summary-card">
          <div class="pd-sum-top">
            <div>
              <div class="pd-name">${p.name}</div>
              <div class="pd-phone">${p.phone ? p.phone : 'Add Phone in Edit'}</div>
            </div>
            <div style="text-align:right">
              <div class="pd-bal ${isRecv ? 'pd-green' : 'pd-red'}">${isRecv ? '&#8601; Receivable' : '&#8599; Payable'}: &#8377; ${DB.fmtNum(Math.abs(bal))}</div>
              <div class="pd-credit">${p.creditLimit ? 'Limit: &#8377;' + DB.fmtNum(p.creditLimit) : 'No Credit Limit Set'}</div>
            </div>
          </div>
          <div class="pd-sum-actions">
            <button class="pd-action-link" onclick="UI.sharePartyMsg(${pid}, 'reminder')">&#128276; Send Reminder</button>
            <div class="pd-vdiv"></div>
            <button class="pd-action-link" onclick="UI.closePartyDetails(); Reports.open('partystmt'); setTimeout(()=>{ if($('psPartySel')) { $('psPartySel').value='${pid}'; Reports.buildPartyStmt(); } }, 120);">&#128196; Send Statement</button>
          </div>
        </div>

        <div class="pd-search-wrap">
          <span class="pd-search-ico">&#128269;</span>
          <input class="pd-search-inp" placeholder="Search Transactions" value="${q.replace(/"/g, '&quot;')}" oninput="UI.renderPartyDetails(${pid}, this.value)">
        </div>

        <div class="pd-txn-list">
          ${txns.map(t => {
            const due = t.balDue !== undefined ? Number(t.balDue) : (t.payStatus === 'credit' ? Number(t.total || 0) : 0);
            const subLbl = t.type === 'Payment-In' || t.type === 'Payment-Out' ? 'Unused' : 'Balance';
            return `
              <div class="pd-txn-card" onclick="${t.items ? `Vouchers.viewInvoice(${t.id})` : `Vouchers.editAnyTxn(${t.id})`}">
                <div class="pd-txn-top">
                  <b>${t.type}</b>
                  <span class="pd-txn-meta">${t.no ? '#' + t.no + ' &bull; ' : ''}${DB.fmtDate(t.date)}</span>
                </div>
                <div class="pd-txn-bot">
                  <div class="pd-amt-col">
                    <span class="pd-lbl">Total</span>
                    <b class="num">&#8377; ${DB.fmtNum(t.total || 0)}</b>
                  </div>
                  <div class="pd-amt-col">
                    <span class="pd-lbl">${subLbl}</span>
                    <b class="num">&#8377; ${DB.fmtNum(due || (t.type.includes('Payment') ? t.total : 0))}</b>
                  </div>
                  <div class="pd-card-icons">
                    <span>&#128424;</span>
                    <span>&#10148;</span>
                    <span>&#8942;</span>
                  </div>
                </div>
              </div>`;
          }).join('') || '<div class="pd-empty">Is party ki abhi koi entry nahi hai.</div>'}
        </div>
      </div>

      <div class="pd-bottom-bar">
        <button class="pd-btn-blue" onclick="UI.partyQuickTxn(${pid}, 'Payment-In')">Take Payment</button>
        <button class="pd-btn-plus" onclick="UI.openPartyMoreSheet(${pid})">+</button>
        <button class="pd-btn-red" onclick="UI.partyQuickTxn(${pid}, 'Sale')">Add Sale</button>
      </div>

      <div class="pd-more-sheet" id="pdMoreSheet">
        <div class="pd-sheet-card">
          <div class="pd-sheet-hdr">
            <b>More Entries for ${p.name}</b>
            <button onclick="document.getElementById('pdMoreSheet').classList.remove('open')">&times;</button>
          </div>
          <div class="pd-sheet-grid">
            <button onclick="UI.partyQuickTxn(${pid}, 'Payment-Out')">&#8599; Payment-Out</button>
            <button onclick="UI.partyQuickTxn(${pid}, 'Purchase')">&#128722; Purchase</button>
            <button onclick="UI.partyQuickTxn(${pid}, 'SaleReturn')">&#8617; Sale Return</button>
            <button onclick="UI.partyQuickTxn(${pid}, 'PurchaseReturn')">&#8618; Purchase Return</button>
          </div>
        </div>
      </div>
    </div>
  `;
};

UI.closePartyDetails = function() {
  const modal = document.getElementById('partyDetailsModalV35');
  if (modal) modal.classList.remove('open');
};

UI.openPartyMoreSheet = function(pid) {
  const sh = document.getElementById('pdMoreSheet');
  if (sh) sh.classList.add('open');
};

UI.partyQuickTxn = function(pid, type) {
  UI.closePartyDetails();
  if (type === 'Payment-In' || type === 'Payment-Out' || type === 'Expense' || type === 'OtherIncome') {
    if (typeof Vouchers.openPayForm === 'function') {
      Vouchers.openPayForm(type);
      setTimeout(() => {
        const sel = $('payParty');
        if (sel) { sel.value = String(pid); }
      }, 80);
      return;
    }
  }
  if (typeof Vouchers.openForm === 'function') {
    Vouchers.openForm(type, pid);
  }
};

UI.sharePartyMsg = function(pid, mode) {
  const p = DB.firmParties().find(x => x.id === pid);
  const f = DB.activeFirm() || {};
  if (!p) return;
  const msg = `Dear ${p.name},\nYour balance with *${f.name || 'Us'}* is Rs.${DB.fmtNum(Math.abs(p.bal || 0))} (${(p.bal||0)>=0?'Receivable':'Payable'}).\nPlease arrange payment at your earliest convenience. Thank you!`;
  if (navigator.share) {
    navigator.share({ title: 'Payment Reminder', text: msg }).catch(() => {});
  } else if (navigator.clipboard) {
    navigator.clipboard.writeText(msg).then(() => EA_Toast('Reminder copied to clipboard!'));
  } else {
    EA_Toast('Reminder ready hai');
  }
};


/* =========================================================
   Salab Accounting v37 — Unified Full-Screen Drawer System
   (Items, Bank/Cash, Invoice/Voucher, BOM/Production)
   ========================================================= */
UI._openFullDrawer = function(id, html) {
  let modal = document.getElementById(id);
  if (!modal) {
    modal = document.createElement('div');
    modal.id = id;
    modal.className = 'modal pd-full-modal';
    document.body.appendChild(modal);
  }
  modal.innerHTML = html;
  modal.classList.add('open');
};

UI._closeFullDrawer = function(id) {
  const modal = document.getElementById(id);
  if (modal) modal.classList.remove('open');
};

/* --- 1. ITEM DETAILS DRAWER --- */
UI.openItemDetails = function(iid, q = '') {
  const it = DB.firmItems().find(x => x.id === iid);
  if (!it) return;
  const stock = Number(it.stock || 0);
  const saleP = Number(it.salePrice || it.price || 0);
  const purP = Number(it.purPrice || it.cost || 0);
  const val = stock * (purP || saleP);
  const query = (q || '').trim().toLowerCase();
  const txns = DB.firmTxns()
    .filter(t => Array.isArray(t.items) && t.items.some(li => String(li.itemId || li.id) === String(iid)))
    .filter(t => !query || `${t.type} ${t.no || ''} ${t.partyName || ''} ${t.date || ''}`.toLowerCase().includes(query))
    .slice()
    .reverse();

  UI._openFullDrawer('itemDetailsModalV37', `
    <div class="pd-screen">
      <div class="pd-hdr">
        <div class="pd-hdr-left">
          <button class="pd-icon-btn" onclick="UI._closeFullDrawer('itemDetailsModalV37')">&#8592;</button>
          <div class="pd-title">Item Details</div>
        </div>
        <div class="pd-hdr-right">
          <button class="pd-icon-btn" title="Edit Item" onclick="UI._closeFullDrawer('itemDetailsModalV37'); Inventory.openItemForm(${iid});">&#9998;</button>
          <button class="pd-icon-btn" title="Delete Item" onclick="UI._closeFullDrawer('itemDetailsModalV37'); Inventory.deleteItem(${iid});">&#128465;</button>
        </div>
      </div>
      <div class="pd-body">
        <div class="pd-summary-card">
          <div class="pd-sum-top">
            <div>
              <div class="pd-name">${it.name}</div>
              <div class="pd-phone">${it.unit || 'Pcs'} &bull; ${it.category || 'General'} ${it.hsn ? '&bull; HSN: ' + it.hsn : ''}</div>
            </div>
            <div style="text-align:right">
              <div class="pd-bal ${stock > 0 ? 'pd-green' : 'pd-red'}">Stock: ${DB.fmtNum(stock)}</div>
              <div class="pd-credit">Value: &#8377; ${DB.fmtNum(val)}</div>
            </div>
          </div>
          <div class="pd-sum-actions">
            <div class="pd-action-link" style="color:#0f172a">Sale: <b>&#8377; ${DB.fmtNum(saleP)}</b></div>
            <div class="pd-vdiv"></div>
            <div class="pd-action-link" style="color:#0f172a">Purchase: <b>&#8377; ${DB.fmtNum(purP)}</b></div>
          </div>
        </div>

        <div class="pd-search-wrap">
          <span class="pd-search-ico">&#128269;</span>
          <input class="pd-search-inp" placeholder="Search Item Transactions" value="${q.replace(/"/g, '&quot;')}" oninput="UI.openItemDetails(${iid}, this.value)">
        </div>

        <div class="pd-txn-list">
          ${txns.map(t => {
            const li = t.items.find(x => String(x.itemId || x.id) === String(iid)) || {};
            return `
              <div class="pd-txn-card" onclick="UI._closeFullDrawer('itemDetailsModalV37'); Vouchers.viewInvoice(${t.id});">
                <div class="pd-txn-top">
                  <b>${t.type} ${t.partyName ? '&bull; ' + t.partyName : ''}</b>
                  <span class="pd-txn-meta">${t.no ? '#' + t.no + ' &bull; ' : ''}${DB.fmtDate(t.date)}</span>
                </div>
                <div class="pd-txn-bot">
                  <div class="pd-amt-col">
                    <span class="pd-lbl">Qty</span>
                    <b class="num">${DB.fmtNum(li.qty || 0)} ${it.unit || ''}</b>
                  </div>
                  <div class="pd-amt-col">
                    <span class="pd-lbl">Rate</span>
                    <b class="num">&#8377; ${DB.fmtNum(li.rate || li.price || 0)}</b>
                  </div>
                  <div class="pd-amt-col" style="text-align:right">
                    <span class="pd-lbl">Amount</span>
                    <b class="num">&#8377; ${DB.fmtNum(li.amt || li.total || 0)}</b>
                  </div>
                </div>
              </div>`;
          }).join('') || '<div class="pd-empty">Is item ki abhi koi entry nahi hai.</div>'}
        </div>
      </div>

      <div class="pd-bottom-bar">
        <button class="pd-btn-blue" onclick="UI._closeFullDrawer('itemDetailsModalV37'); Vouchers.openForm('Purchase');">+ Purchase</button>
        <button class="pd-btn-plus" onclick="UI._closeFullDrawer('itemDetailsModalV37'); if(typeof Manufacturing!=='undefined' && Manufacturing.openProduceModal) Manufacturing.openProduceModal(); else Inventory.openItemForm(${iid});">&#9881;</button>
        <button class="pd-btn-red" onclick="UI._closeFullDrawer('itemDetailsModalV37'); Vouchers.openForm('Sale');">+ Sale</button>
      </div>
    </div>
  `);
};

/* --- 2. BANK / CASH ACCOUNT DRAWER --- */
UI.openBankDetails = function(bankId, q = '') {
  const b = (DB.firmBanks() || []).find(x => String(x.id) === String(bankId));
  if (!b) return;
  const bal = Number(b.bal || b.opening || 0);
  const query = (q || '').trim().toLowerCase();
  const txns = (DB.firmTxns() || [])
    .filter(t => String(t.bankId || '') === String(bankId) || String(t.toBankId || '') === String(bankId))
    .filter(t => !query || `${t.type} ${t.partyName || ''} ${t.note || ''} ${t.date || ''}`.toLowerCase().includes(query))
    .slice()
    .reverse();

  UI._openFullDrawer('bankDetailsModalV37', `
    <div class="pd-screen">
      <div class="pd-hdr">
        <div class="pd-hdr-left">
          <button class="pd-icon-btn" onclick="UI._closeFullDrawer('bankDetailsModalV37')">&#8592;</button>
          <div class="pd-title">${b.name || 'Bank Account'}</div>
        </div>
        <div class="pd-hdr-right">
          <button class="pd-icon-btn" title="Edit Opening" onclick="UI._closeFullDrawer('bankDetailsModalV37'); if(Reports.editBankOpening) Reports.editBankOpening(${b.id});">&#9998;</button>
        </div>
      </div>
      <div class="pd-body">
        <div class="pd-summary-card">
          <div class="pd-sum-top">
            <div>
              <div class="pd-name">${b.name || 'Account'}</div>
              <div class="pd-phone">${b.accNo ? 'A/c: ' + b.accNo : 'Bank / Cash Account'}</div>
            </div>
            <div style="text-align:right">
              <div class="pd-bal ${bal >= 0 ? 'pd-green' : 'pd-red'}">&#8377; ${DB.fmtNum(Math.abs(bal))}</div>
              <div class="pd-credit">Opening: &#8377; ${DB.fmtNum(b.opening || 0)}</div>
            </div>
          </div>
        </div>

        <div class="pd-search-wrap">
          <span class="pd-search-ico">&#128269;</span>
          <input class="pd-search-inp" placeholder="Search Account Entries" value="${q.replace(/"/g, '&quot;')}" oninput="UI.openBankDetails('${bankId}', this.value)">
        </div>

        <div class="pd-txn-list">
          ${txns.map(t => `
            <div class="pd-txn-card" onclick="UI._closeFullDrawer('bankDetailsModalV37'); if(typeof Vouchers.editAnyTxn==='function') Vouchers.editAnyTxn(${t.id});">
              <div class="pd-txn-top">
                <b>${t.type} ${t.partyName ? '&bull; ' + t.partyName : ''}</b>
                <span class="pd-txn-meta">${DB.fmtDate(t.date)}</span>
              </div>
              <div class="pd-txn-bot">
                <div class="pd-amt-col"><span class="pd-lbl">${t.note || 'Entry'}</span></div>
                <b class="num">&#8377; ${DB.fmtNum(t.total || 0)}</b>
              </div>
            </div>
          `).join('') || '<div class="pd-empty">Is account me abhi koi entry nahi hai.</div>'}
        </div>
      </div>

      <div class="pd-bottom-bar">
        <button class="pd-btn-blue" onclick="UI._closeFullDrawer('bankDetailsModalV37'); Vouchers.openPayForm('Payment-In');">+ Deposit</button>
        <button class="pd-btn-plus" onclick="UI._closeFullDrawer('bankDetailsModalV37'); if(Reports.renderCashBank) Reports.renderCashBank();">&#8644;</button>
        <button class="pd-btn-red" onclick="UI._closeFullDrawer('bankDetailsModalV37'); Vouchers.openPayForm('Payment-Out');">+ Withdraw</button>
      </div>
    </div>
  `);
};

/* --- 3. BOM / PRODUCTION DRAWER --- */
UI.openBomDetails = function(bomId) {
  const b = (DB.firmBoms() || []).find(x => String(x.id) === String(bomId));
  if (!b) return;
  const mats = b.materials || b.items || [];
  UI._openFullDrawer('bomDetailsModalV37', `
    <div class="pd-screen">
      <div class="pd-hdr">
        <div class="pd-hdr-left">
          <button class="pd-icon-btn" onclick="UI._closeFullDrawer('bomDetailsModalV37')">&#8592;</button>
          <div class="pd-title">BOM / Production</div>
        </div>
        <div class="pd-hdr-right">
          <button class="pd-icon-btn" title="Edit BOM" onclick="UI._closeFullDrawer('bomDetailsModalV37'); Manufacturing.openBomForm(${b.fgId || b.id}, '${(b.variant || b.fgVariant || '').replace(/'/g, '')}');">&#9998;</button>
        </div>
      </div>
      <div class="pd-body">
        <div class="pd-summary-card">
          <div class="pd-name">${b.name || b.fgName || 'Finished Good'}</div>
          <div class="pd-phone">Output Qty: ${DB.fmtNum(b.qty || b.outputQty || 1)}</div>
        </div>
        <div class="pd-txn-list">
          ${mats.map(m => `
            <div class="pd-txn-card">
              <div class="pd-txn-top"><b>${m.name || 'Raw Material'}</b><span class="num">${DB.fmtNum(m.qty || 0)} ${m.unit || ''}</span></div>
            </div>
          `).join('') || '<div class="pd-empty">No raw materials listed.</div>'}
        </div>
      </div>
      <div class="pd-bottom-bar">
        <button class="pd-btn-blue" onclick="UI._closeFullDrawer('bomDetailsModalV37'); Manufacturing.openBomForm(${b.fgId || b.id}, '${(b.variant || b.fgVariant || '').replace(/'/g, '')}');">Edit BOM</button>
        <button class="pd-btn-red" onclick="UI._closeFullDrawer('bomDetailsModalV37'); Manufacturing.openProduceModal(${b.id});">+ Produce</button>
      </div>
    </div>
  `);
};
