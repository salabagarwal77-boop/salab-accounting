const Company = {
  sigData: '',
  logoData: '',

  unlockApp() {
    const val = $('pinUnlockInp').value.trim();
    if (val === DB.state.pin) {
      $('pinScreen').style.display = 'none';
      $('pinUnlockInp').value = '';
    } else {
      alert('Galat PIN! Dobara try karein.');
    }
  },

  openManager() {
    UI.openModal('firmModal');
    $('firmModalTitle').textContent = 'Select, Archive or Add Company';
    const firms = DB.state.firms;
    const listHtml = firms.map(f => `
      <div class="row-item" style="border:${f.id === DB.state.activeFirmId ? '2px solid var(--blue)' : '1px solid var(--border)'}" onclick="Company.switchFirm(${f.id})">
        <div>
          <div class="row-title">${f.name} ${f.isArchived ? '<span style="font-size:10px;background:#fef3c7;color:#92400e;padding:1px 6px;border-radius:8px">CLOSED FY</span>' : ''}</div>
          <div class="row-sub">${f.gstin || 'Unregistered'} &bull; ${f.state}</div>
        </div>
        <div style="display:flex;gap:5px;align-items:center">
          ${f.id === DB.state.activeFirmId ? '<span class="green" style="font-size:11px;font-weight:700">ACTIVE</span>' : ''}
          <button class="btn-pill-blue" onclick="event.stopPropagation();Company.openEditFirm(${f.id})">Edit</button>
          <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="event.stopPropagation();Company.deleteFirm(${f.id})">Del</button>
        </div>
      </div>`).join('');

    $('firmModalBody').innerHTML = `
      ${listHtml || '<p style="color:var(--muted);font-size:13px;margin-bottom:12px">Abhi tak koi firm add nahi ki gayi hai.</p>'}
      <button class="btn-full" onclick="Company.openAddFirm(false)">+ Add New Firm / Company</button>
    `;
  },

  deleteFirm(firmId) {
    const f = DB.state.firms.find(x => x.id === firmId);
    if (!f) return;
    if (f.isArchived) return this.exportAndDeleteArchive(firmId);
    if (!confirm(`WARNING: Kya aap firm "${f.name}" aur uske saare items, parties, bills, BOMs ko PERMANENTLY delete karna chahte hain?`)) return;
    if (!confirm(`Final Confirm: "${f.name}" ka saara data hamesha ke liye delete ho jayega. Continue?`)) return;
    DB.state.firms = DB.state.firms.filter(x => x.id !== firmId);
    DB.state.parties = (DB.state.parties || []).filter(x => x.firmId !== firmId);
    DB.state.items = (DB.state.items || []).filter(x => x.firmId !== firmId);
    DB.state.txns = (DB.state.txns || []).filter(x => x.firmId !== firmId);
    DB.state.boms = (DB.state.boms || []).filter(x => x.firmId !== firmId);
    DB.state.productions = (DB.state.productions || []).filter(x => x.firmId !== firmId);
    DB.state.recycleBin = (DB.state.recycleBin || []).filter(x => x.firmId !== firmId);
    if (DB.state.activeFirmId === firmId) {
      DB.state.activeFirmId = DB.state.firms.length ? DB.state.firms[0].id : null;
    }
    DB.save();
    this.openManager();
  },

  exportAndDeleteArchive(firmId) {
    const f = DB.state.firms.find(x => x.id === firmId);
    if (!f) return;
    if (!confirm(`Kya aap "${f.name}" ko delete karna chahte hain? (Current FY par koi asar nahi padega)`)) return;
    if (confirm('Delete karne se pehle kya is Closed FY ki backup (.json) file download karna chahte hain taaki baad me zaroorat padne par restore kar sakein?')) {
      const pack = {
        firms: [f],
        banks: DB.state.banks.filter(x => x.firmId === firmId),
        parties: DB.state.parties.filter(x => x.firmId === firmId),
        items: DB.state.items.filter(x => x.firmId === firmId),
        txns: DB.state.txns.filter(x => x.firmId === firmId),
        boms: DB.state.boms.filter(x => x.firmId === firmId),
        productions: DB.state.productions.filter(x => x.firmId === firmId),
        godowns: DB.state.godowns.filter(x => x.firmId === firmId)
      };
      const blob = new Blob([JSON.stringify(pack, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = f.name.replace(/[^a-zA-Z0-9_-]/g, '_') + '.json';
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    ['firms','banks','parties','items','txns','boms','productions','godowns','transfers','cheques','loans','assets','recycleBin'].forEach(k => {
      if (k === 'firms') DB.state.firms = DB.state.firms.filter(x => x.id !== firmId);
      else DB.state[k] = (DB.state[k] || []).filter(x => x.firmId !== firmId);
    });
    if (DB.state.activeFirmId === firmId) {
      DB.state.activeFirmId = DB.state.firms.length ? DB.state.firms[0].id : null;
    }
    DB.save();
    this.openManager();
  },

  openSettings() {
    const f = DB.activeFirm();
    if (!f) return this.openAddFirm(true);
    this.openEditFirm(f.id);
  },

  openAddFirm(isFirst) {
    UI.openModal('firmModal');
    $('firmModalTitle').textContent = isFirst ? 'Setup Your First Firm' : 'Add New Firm';
    this.renderFirmForm(null);
  },

  openEditFirm(id) {
    const f = DB.state.firms.find(x => x.id === id);
    UI.openModal('firmModal');
    $('firmModalTitle').textContent = 'Firm, Logo, Signature & Security';
    this.renderFirmForm(f);
  },

  onImagePick(e, target) {
    const file = e.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = ev => {
      if (target === 'logo') {
        this.logoData = ev.target.result;
        if ($('logoPreview')) $('logoPreview').innerHTML = `<img src="${this.logoData}" style="max-height:48px;border-radius:6px">`;
      } else {
        this.sigData = ev.target.result;
        this.initSigPad();
      }
    };
    reader.readAsDataURL(file);
  },

  renderFirmForm(f) {
    this.sigData = f ? (f.sig || '') : '';
    this.logoData = f ? (f.logo || '') : '';
    const stateOpts = INDIAN_STATES.map(s => `<option value="${s}" ${(f && f.state === s) ? 'selected' : ''}>${s}</option>`).join('');
    $('firmModalBody').innerHTML = `
      <input type="hidden" id="fId" value="${f ? f.id : ''}">
      <div style="display:flex;align-items:center;gap:10px;margin-bottom:10px;background:#f8fafc;padding:8px;border-radius:8px">
        <div id="logoPreview">${this.logoData ? `<img src="${this.logoData}" style="max-height:48px;border-radius:6px">` : '<span class="muted" style="font-size:11px">No Logo</span>'}</div>
        <div style="flex:1">
          <div style="font-size:12px;font-weight:700">Firm Logo (Gallery Image)</div>
          <input type="file" accept="image/*" onchange="Company.onImagePick(event,'logo')" style="font-size:11px;margin-top:3px">
        </div>
      </div>
      <input class="inp" id="fName" value="${f ? f.name : ''}" placeholder="Business / Firm Name *">
      <div class="grid2">
        <input class="inp" id="fPhone" type="tel" value="${f ? f.phone : ''}" placeholder="Phone Number">
        <input class="inp" id="fEmail" type="email" value="${f ? f.email : ''}" placeholder="Email ID">
      </div>
      <div class="grid2">
        <input class="inp" id="fGstin" value="${f ? f.gstin : ''}" placeholder="GSTIN (Optional)" style="text-transform:uppercase">
        <select class="inp" id="fState">${stateOpts}</select>
      </div>
      <input class="inp" id="fAddr" value="${f ? f.addr : ''}" placeholder="Complete Business Address">
      <div style="font-size:12px;font-weight:700;margin:6px 0 4px;color:var(--blue)">DEFAULT BANK, UPI &amp; SECURITY PIN</div>
      <div class="grid2">
        <input class="inp" id="fBank" value="${f ? f.bank : ''}" placeholder="Primary Bank Name & Branch">
        <input class="inp" id="fAc" value="${f ? f.ac : ''}" placeholder="Account Number">
      </div>
      <div class="grid2">
        <input class="inp" id="fIfsc" value="${f ? f.ifsc : ''}" placeholder="IFSC Code" style="text-transform:uppercase">
        <input class="inp" id="fUpi" value="${f ? f.upi : ''}" placeholder="UPI ID (e.g. name@okaxis)">
      </div>
      <div class="grid2">
        <input class="inp" id="fLoyaltyRate" type="number" value="${f ? (f.loyaltyPct || '') : ''}" placeholder="Loyalty Earn % (e.g. 1)">
        <input class="inp" id="fAppPin" maxlength="4" inputmode="numeric" value="${DB.state.pin || ''}" placeholder="4-Digit App PIN (Optional)">
      </div>
      <div style="font-size:12px;font-weight:700;margin:6px 0 4px;color:var(--blue)">INVOICE SERIES &amp; PREFIX</div>
      <div class="grid2">
        <input class="inp" id="fInvPrefix" value="${f ? (f.invPrefix || '') : ''}" placeholder="Prefix (e.g. OH/26-27/)">
        <input class="inp" id="fInvStart" type="number" value="${f ? (f.invStart || 1) : 1}" placeholder="Starting No (default 1)">
      </div>
      <div style="font-size:12px;font-weight:700;margin:6px 0 4px;color:var(--blue)">AUTHORIZED SIGNATURE (DRAW OR UPLOAD IMAGE)</div>
      <div style="margin-bottom:6px;font-size:11.5px;background:#f8fafc;padding:7px;border-radius:8px">
        Upload Signature Photo: <input type="file" accept="image/*" onchange="Company.onImagePick(event,'sig')" style="font-size:11px">
      </div>
      <canvas id="sigCanvas" class="sig-pad" width="420" height="95"></canvas>
      <div style="display:flex;justify-content:space-between;margin-bottom:10px">
        <button type="button" class="btn-pill-blue" onclick="Company.clearSig()">Clear Signature</button>
        <span style="font-size:11px;color:var(--muted)">Draw ya Upload dono me se koi bhi use karein</span>
      </div>
      <button class="btn-full" onclick="Company.saveFirm()">Save Firm Details</button>
    `;
    setTimeout(() => this.initSigPad(), 50);
  },

  initSigPad() {
    const c = $('sigCanvas');
    if (!c) return;
    const ctx = c.getContext('2d');
    ctx.clearRect(0, 0, c.width, c.height);
    ctx.strokeStyle = '#111827';
    ctx.lineWidth = 2;
    ctx.lineCap = 'round';
    if (this.sigData) {
      const img = new Image();
      img.onload = () => {
        const ratio = Math.min(c.width / img.width, c.height / img.height);
        const w = img.width * ratio, h = img.height * ratio;
        ctx.drawImage(img, (c.width - w) / 2, (c.height - h) / 2, w, h);
      };
      img.src = this.sigData;
    }
    let drawing = false;
    const pos = e => {
      const r = c.getBoundingClientRect();
      const t = e.touches ? e.touches[0] : e;
      return { x: (t.clientX - r.left) * (c.width / r.width), y: (t.clientY - r.top) * (c.height / r.height) };
    };
    const start = e => { drawing = true; const p = pos(e); ctx.beginPath(); ctx.moveTo(p.x, p.y); };
    const move = e => { if (!drawing) return; e.preventDefault(); const p = pos(e); ctx.lineTo(p.x, p.y); ctx.stroke(); };
    const end = () => { if (drawing) { drawing = false; this.sigData = c.toDataURL(); } };
    c.onmousedown = start; c.onmousemove = move; window.onmouseup = end;
    c.ontouchstart = start; c.ontouchmove = move; c.ontouchend = end;
  },

  clearSig() {
    const c = $('sigCanvas');
    if (c) c.getContext('2d').clearRect(0, 0, c.width, c.height);
    this.sigData = '';
  },

  saveFirm() {
    const name = $('fName').value.trim();
    if (!name) return alert('Firm Name daalna zaroori hai');
    const idVal = $('fId').value;
    const existing = idVal ? DB.state.firms.find(x => x.id === Number(idVal)) : null;
    const bankName = $('fBank').value.trim();
    const acNo = $('fAc').value.trim();
    const ifsc = $('fIfsc').value.trim().toUpperCase();

    const obj = {
      id: idVal ? Number(idVal) : Date.now(),
      name,
      phone: $('fPhone').value.trim(),
      email: $('fEmail').value.trim(),
      gstin: $('fGstin').value.trim().toUpperCase(),
      state: $('fState').value,
      addr: $('fAddr').value.trim(),
      bank: bankName,
      ac: acNo,
      ifsc,
      upi: $('fUpi').value.trim(),
      loyaltyPct: Number($('fLoyaltyRate').value) || 0,
      logo: this.logoData,
      sig: this.sigData,
      invPrefix: $('fInvPrefix') ? $('fInvPrefix').value.trim() : '',
      invStart: $('fInvStart') ? (Number($('fInvStart').value) || 1) : 1,
      tpl: existing && existing.tpl ? existing.tpl : Object.assign({}, DEFAULT_TPL)
    };
    const newPin = $('fAppPin').value.trim();
    if (newPin && newPin.length !== 4) return alert('PIN 4 digits ka hona chahiye ya khali chhodein');
    DB.state.pin = newPin;

    if (idVal) {
      const idx = DB.state.firms.findIndex(x => x.id === obj.id);
      if (idx >= 0) DB.state.firms[idx] = obj;
    } else {
      DB.state.firms.push(obj);
      DB.state.activeFirmId = obj.id;
      DB.state.godowns.push({ id: Date.now() + 5, firmId: obj.id, name: 'Main Location' });
      if (bankName) {
        DB.state.banks.push({ id: Date.now() + 9, firmId: obj.id, name: bankName, ac: acNo, ifsc, opening: 0 });
      }
    }
    UI.closeAll();
    DB.save();
  },

  switchFirm(id) {
    DB.state.activeFirmId = id;
    UI.closeAll();
    DB.save();
  },

  openTemplateSettings() {
    const f = DB.activeFirm();
    if (!f) return this.openAddFirm(true);
    const t = Object.assign({}, DEFAULT_TPL, f.tpl || {});
    UI.openModal('firmModal');
    $('firmModalTitle').textContent = 'Customize Bill Template';
    const chk = (id, lbl, val) => `<div class="toggle-row"><span>${lbl}</span><input type="checkbox" id="${id}" ${val ? 'checked' : ''} style="width:18px;height:18px"></div>`;
    $('firmModalBody').innerHTML = `
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Default Invoice Theme</label>
          <select class="inp" id="tplTheme">
            <option value="classic" ${t.theme==='classic'?'selected':''}>A4 Classic GST Grid</option>
            <option value="tally" ${t.theme==='tally'?'selected':''}>A4 Tally Classic (GST)</option>
            <option value="modern" ${t.theme==='modern'?'selected':''}>A4 Modern Header</option>
            <option value="a5" ${t.theme==='a5'?'selected':''}>A5 Compact (Half Page)</option>
            <option value="thermal80" ${t.theme==='thermal80'?'selected':''}>Thermal 80mm</option>
            <option value="thermal58" ${t.theme==='thermal58'?'selected':''}>Thermal 58mm</option>
          </select>
        </div>
        <div>
          <label class="muted" style="font-size:11px">Theme Accent Color</label>
          <select class="inp" id="tplAccent">
            <option value="#1976d2" ${t.accent==='#1976d2'?'selected':''}>Classic Blue</option>
            <option value="#111827" ${t.accent==='#111827'?'selected':''}>Classic Black</option>
            <option value="#b91c1c" ${t.accent==='#b91c1c'?'selected':''}>Crimson Red</option>
            <option value="#047857" ${t.accent==='#047857'?'selected':''}>Emerald Green</option>
            <option value="#0f766e" ${t.accent==='#0f766e'?'selected':''}>Deep Teal</option>
          </select>
        </div>
      </div>
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Default Copy Label</label>
          <select class="inp" id="tplCopy">
            <option value="ORIGINAL" ${t.copyTag==='ORIGINAL'?'selected':''}>ORIGINAL</option>
            <option value="DUPLICATE" ${t.copyTag==='DUPLICATE'?'selected':''}>DUPLICATE</option>
            <option value="TRIPLICATE" ${t.copyTag==='TRIPLICATE'?'selected':''}>TRIPLICATE</option>
          </select>
        </div>
        <div>
          <label class="muted" style="font-size:11px">Logo Size (px)</label>
          <input class="inp" id="tplLogoSize" type="number" value="${t.logoSize || 48}">
        </div>
      </div>
      ${chk('tplLogo', 'Show Firm Logo on Bill', t.showLogo)}
      ${chk('tplHsn', 'Show HSN/SAC Column', t.showHsn)}
      ${chk('tplGst', 'Show GST % Column & Tax Breakup', t.showGst)}
      ${chk('tplDiscCol', 'Show Item Discount Column', t.showDiscCol)}
      ${chk('tplFreeCol', 'Show Free Qty Column', t.showFreeCol)}
      ${chk('tplBatch', 'Show Batch / Expiry / Serial Info', t.showBatch)}
      ${chk('tplTrans', 'Show E-Way Bill, Transport & Vehicle', t.showTransport)}
      ${chk('tplChallanAmt', 'Print Amount on Delivery Challan', t.printChallanAmt)}
      ${chk('tplBank', 'Show Bank Details Box', t.showBank)}
      ${chk('tplQr', 'Show Offline UPI Payment QR Code', t.showQr)}
      ${chk('tplSig', 'Show Digital Signature', t.showSig)}
      ${chk('tplTerms', 'Show Terms & Conditions', t.showTerms)}
      <textarea class="inp" id="tplTermsText" rows="2" placeholder="Terms & Conditions..." style="margin-top:8px">${t.terms || ''}</textarea>
      <button class="btn-full" onclick="Company.saveTemplateSettings()">Save Bill Template</button>
    `;
  },

  saveTemplateSettings() {
    const f = DB.activeFirm();
    if (!f) return;
    f.tpl = {
      theme: $('tplTheme').value,
      accent: $('tplAccent').value,
      copyTag: $('tplCopy').value,
      logoSize: Number($('tplLogoSize').value) || 48,
      showLogo: $('tplLogo').checked,
      showHsn: $('tplHsn').checked,
      showGst: $('tplGst').checked,
      showDiscCol: $('tplDiscCol').checked,
      showFreeCol: $('tplFreeCol').checked,
      showBatch: $('tplBatch').checked,
      showTransport: $('tplTrans').checked,
      printChallanAmt: $('tplChallanAmt').checked,
      showBank: $('tplBank').checked,
      showQr: $('tplQr').checked,
      showSig: $('tplSig').checked,
      showTerms: $('tplTerms').checked,
      terms: $('tplTermsText').value
    };
    UI.closeAll();
    DB.save();
    alert('Bill Template Saved!');
  },

  openAppSettings() {
    const p = DB.state.prefs;
    const pf = p.partyFields || DEFAULT_PREFS.partyFields;
    UI.openModal('firmModal');
    $('firmModalTitle').textContent = 'General, Tax & Party Field Settings';
    const chk = (id, lbl, val) => `<div class="toggle-row"><span>${lbl}</span><input type="checkbox" id="${id}" ${val ? 'checked' : ''} style="width:18px;height:18px"></div>`;
    $('firmModalBody').innerHTML = `
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Amount Decimal Places</label>
          <select class="inp" id="prefDec">
            <option value="0" ${p.decimals==0?'selected':''}>0 (Whole Number)</option>
            <option value="2" ${p.decimals==2?'selected':''}>2 (e.g. 100.50)</option>
            <option value="3" ${p.decimals==3?'selected':''}>3 (e.g. 100.500)</option>
          </select>
        </div>
        <div>
          <label class="muted" style="font-size:11px">Date Format</label>
          <select class="inp" id="prefDateFmt">
            <option value="dd/MM/yyyy" ${p.dateFmt==='dd/MM/yyyy'?'selected':''}>dd/MM/yyyy</option>
            <option value="yyyy-MM-dd" ${p.dateFmt==='yyyy-MM-dd'?'selected':''}>yyyy-MM-dd</option>
          </select>
        </div>
      </div>
      ${chk('prefCashDef', 'Cash Sale by Default (on New Bill)', p.cashSaleDefault)}
      ${chk('prefAutoPrice', 'Auto Update Item Sale Price from Bill', p.autoUpdateSalePrice)}
      <div style="margin:6px 0">
        <label class="muted" style="font-size:11px">Auto-Manufacture on Sale (BOM Backflush)</label>
        <select class="inp" id="prefAutoMfg" style="margin-top:3px">
          <option value="off" ${(p.autoMfgOnSale||'off')==='off'?'selected':''}>OFF (Manual Manufacturing Only)</option>
          <option value="always" ${p.autoMfgOnSale==='always'?'selected':''}>ON: Auto-Manufacture Full Sold Qty</option>
          <option value="shortage" ${p.autoMfgOnSale==='shortage'?'selected':''}>ON: Auto-Manufacture Only Stock Shortage</option>
        </select>
      </div>
      ${chk('prefLiveProf', 'Show Live Profit while making Sale Bill', p.showLiveProfit)}
      ${chk('prefComp', 'Composition Scheme (0% GST on Sales)', p.compositeScheme)}
      ${chk('prefRcm', 'Enable Reverse Charge (RCM) Tag on Purchase', p.rcmEnabled)}
      <div style="font-size:12px;font-weight:700;margin:10px 0 6px;color:var(--blue)">PARTY ADDITIONAL CUSTOM FIELDS (AADHAAR / PAN)</div>
      ${[0,1,2].map(idx => `
        <div style="display:flex;gap:6px;align-items:center;margin-bottom:6px">
          <input type="checkbox" id="pfEn${idx}" ${pf[idx]?.enabled?'checked':''}>
          <input class="inp" id="pfName${idx}" value="${pf[idx]?.name||''}" placeholder="Field ${idx+1} Name" style="margin:0;flex:1">
          <label style="font-size:11px"><input type="checkbox" id="pfPrt${idx}" ${pf[idx]?.print?'checked':''}> Print</label>
        </div>`).join('')}
      <button class="btn-full" onclick="Company.saveAppSettings()">Save Preferences</button>
    `;
  },

  saveAppSettings() {
    DB.state.prefs = {
      decimals: Number($('prefDec').value),
      qtyDecimals: 2,
      dateFmt: $('prefDateFmt').value,
      cashSaleDefault: $('prefCashDef').checked,
      autoUpdateSalePrice: $('prefAutoPrice').checked,
      autoMfgOnSale: $('prefAutoMfg').value,
      showLiveProfit: $('prefLiveProf').checked,
      compositeScheme: $('prefComp').checked,
      rcmEnabled: $('prefRcm').checked,
      partyFields: [0,1,2].map(i => ({
        enabled: $('pfEn'+i).checked,
        name: $('pfName'+i).value.trim() || `Field ${i+1}`,
        print: $('pfPrt'+i).checked
      }))
    };
    UI.closeAll();
    DB.save();
    alert('Settings Updated!');
  },

  openUtilities() {
    if (!DB.activeFirm()) return this.openAddFirm(true);
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Utilities & Data Tools';
    $('utilBody').innerHTML = `
      <div class="row-item" style="border-color:var(--blue);background:#eff6ff" onclick="Reports.openJournalModal()"><div><b style="color:var(--blue)">Journal Voucher (JV / Dr-Cr)</b><div class="row-sub">Depreciation, Capital, Drawings, GST set-off</div></div><span>&rsaquo;</span></div>
      <div class="row-item" style="border-color:#fed7aa;background:#fff7ed" onclick="Reports.openAuditAndLockModal()"><div><b style="color:#9a3412">Book Lock &amp; Audit Trail</b><div class="row-sub">Entries lock date &amp; edit/delete history log</div></div><span>&rsaquo;</span></div>
      <div class="row-item" style="border-color:#bbf7d0;background:#f0fdf4" onclick="Reports.openDeprEmiModal()"><div><b style="color:var(--green)">Depreciation &amp; Loan EMI Split</b><div class="row-sub">One-tap asset depreciation &amp; EMI principal/interest split</div></div><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Vouchers.openRecycleBin()"><div><b>Recycle Bin</b><div class="row-sub">Deleted bills wapas restore karein</div></div><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Company.bulkUpdateTax()"><div><b>Bulk Update Tax Slab</b><div class="row-sub">Sabhi items ka GST % ek saath badlein</div></div><span>&rsaquo;</span></div>
      <div class="row-item" onclick="DB.exportCsv('Items_List',[['Code','Name','HSN','Unit','SecUnit','Conv','SaleRate','WholeRate','Cost','GST','Stock'],...DB.firmItems().map(i=>[i.code||'',i.name,i.hsn,i.unit,i.secUnit||'',i.conv||'',i.saleRate,i.wholeRate||'',i.purchRate||0,i.gst,i.stock])])"><div><b>Export All Items (CSV / Excel)</b><div class="row-sub">Poori item list download karein</div></div><span>&rsaquo;</span></div>
      <div class="row-item" onclick="Company.closeFinancialYear()"><div><b>Close Financial Year</b><div class="row-sub">Purane transactions archive karke naya FY shuru karein</div></div><span>&rsaquo;</span></div>
    `;
  },

  bulkUpdateTax() {
    const newGst = prompt('Sabhi items ke liye naya GST % enter karein (0, 5, 12, 18, ya 28):');
    if (newGst === null) return;
    const val = Number(newGst);
    if (![0, 5, 12, 18, 28].includes(val)) return alert('Valid GST slab (0, 5, 12, 18, 28) daalein');
    DB.firmItems().forEach(i => { i.gst = val; });
    UI.closeAll();
    DB.save();
    alert(`Sabhi items par GST ${val}% update ho gaya!`);
  },

  closeFinancialYear() {
    const f = DB.activeFirm();
    if (!f) return;
    const fyLabel = prompt('Purane Financial Year ka naam likhein (jaise FY 2025-26):', 'FY 2025-26');
    if (!fyLabel) return;
    if (!confirm(`Isse "${f.name} (${fyLabel})" ek alag Archived Firm ban jayegi jisme purane saal ke saare bills safe rahenge, aur aapki main firm "${f.name}" me closing balances ke saath naya FY shuru ho jayega. Continue karein?`)) return;

    const oldFirmId = f.id;
    const archId = Date.now();
    const archFirm = Object.assign({}, f, { id: archId, name: `${f.name} (${fyLabel})`, isArchived: true });
    DB.state.firms.push(archFirm);

    // Move all old transactions & production logs to the archived firm
    DB.state.txns.forEach(t => { if (t.firmId === oldFirmId) t.firmId = archId; });
    DB.state.productions.forEach(p => { if (p.firmId === oldFirmId) p.firmId = archId; });
    DB.state.transfers.forEach(tr => { if (tr.firmId === oldFirmId) tr.firmId = archId; });

    // Clone parties, items, banks, boms snapshot into archived firm so old reports/bills remain intact
    const cloneToArch = (arr) => {
      arr.filter(x => x.firmId === oldFirmId).forEach((row, i) => {
        arr.push(Object.assign({}, row, { id: archId + i + Math.floor(Math.random()*99999), firmId: archId }));
      });
    };
    cloneToArch(DB.state.parties);
    cloneToArch(DB.state.items);
    cloneToArch(DB.state.banks);
    cloneToArch(DB.state.boms);

    UI.closeAll();
    DB.save();
    alert(`Financial Year Closed! Purana data "${archFirm.name}" me archive ho gaya hai (Switch Firm se kabhi bhi dekh ya delete kar sakte hain).`);
  }
};
