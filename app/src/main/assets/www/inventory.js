const Inventory = {
  fromInvoice: false,

  renderPartyCustomInputs(existingCustom = {}) {
    const fields = (DB.state.prefs && DB.state.prefs.partyFields) || [];
    const enabled = fields.filter(f => f.enabled);
    if (!enabled.length) return '';
    return `<div style="font-size:11.5px;font-weight:700;color:var(--blue);margin:4px 0">ADDITIONAL PARTY FIELDS</div>` +
      enabled.map(f => `<input class="inp p-cust-inp" data-fname="${f.name}" value="${existingCustom[f.name] || ''}" placeholder="${f.name}">`).join('');
  },

  populateCustomGroups() {
    const pGrps = DB.state.partyGroups || ['General', 'Wholesale', 'Retail', 'Distributor'];
    const iGrps = DB.state.itemGroups || ['Goods', 'Service', 'Raw Material', 'Finished Goods', 'Packing'];
    if ($('pGroup')) $('pGroup').innerHTML = pGrps.map(g => `<option value="${g}">Group: ${g}</option>`).join('');
    if ($('iType')) $('iType').innerHTML = iGrps.map(g => `<option value="${g}">Group: ${g}</option>`).join('');
  },

  addCustomGroup(kind) {
    const label = kind === 'party' ? 'Party Group' : 'Item Group / Category';
    const name = prompt(`Naya ${label} ka naam enter karein:`);
    if (!name || !name.trim()) return;
    const clean = name.trim();
    if (kind === 'party') {
      if (!DB.state.partyGroups.includes(clean)) DB.state.partyGroups.push(clean);
      this.populateCustomGroups();
      $('pGroup').value = clean;
    } else {
      if (!DB.state.itemGroups.includes(clean)) DB.state.itemGroups.push(clean);
      this.populateCustomGroups();
      $('iType').value = clean;
    }
    DB.save();
  },

  openPartyForm(fromInv = false, editId = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    this.fromInvoice = fromInv;
    UI.openModal('partyModal');
    DB.populateStates();
    this.populateCustomGroups();
    if (editId) {
      const p = DB.firmParties().find(x => x.id === editId);
      $('partyModalTitle').textContent = 'Edit Party';
      if ($('pDelModalBtn')) $('pDelModalBtn').style.display = 'block';
      $('pEditId').value = p.id;
      $('pName').value = p.name;
      $('pPhone').value = p.phone || '';
      $('pGstin').value = p.gstin || '';
      $('pAddr').value = p.addr || '';
      $('pShipAddr').value = p.shipAddr || '';
      $('pState').value = p.state || INDIAN_STATES[0];
      $('pGroup').value = p.group || 'General';
      $('pCreditLimit').value = p.creditLimit || '';
      $('pLoyalty').value = p.loyalty || 0;
      $('pBal').value = Math.abs(p.bal);
      $('pBalType').value = p.bal >= 0 ? 'get' : 'give';
      $('partyCustomFieldsBox').innerHTML = this.renderPartyCustomInputs(p.custom || {});
    } else {
      $('partyModalTitle').textContent = 'Add New Party';
      if ($('pDelModalBtn')) $('pDelModalBtn').style.display = 'none';
      ['pEditId','pName','pPhone','pGstin','pAddr','pShipAddr','pCreditLimit','pLoyalty','pBal'].forEach(k => $(k).value = '');
      $('pGroup').value = 'General';
      $('pBalType').value = 'get';
      $('partyCustomFieldsBox').innerHTML = this.renderPartyCustomInputs({});
    }
  },

  saveParty() {
    const name = $('pName').value.trim();
    if (!name) return alert('Party Name enter karein');
    const editId = $('pEditId').value;
    const rawBal = Number($('pBal').value) || 0;
    const bal = $('pBalType').value === 'get' ? rawBal : -rawBal;
    const custom = {};
    document.querySelectorAll('.p-cust-inp').forEach(inp => {
      if (inp.value.trim()) custom[inp.dataset.fname] = inp.value.trim();
    });

    const existing = editId ? DB.firmParties().find(x => x.id === Number(editId)) : null;
    const obj = {
      id: editId ? Number(editId) : Date.now(),
      firmId: DB.state.activeFirmId,
      name,
      phone: $('pPhone').value.trim(),
      gstin: $('pGstin').value.trim().toUpperCase(),
      addr: $('pAddr').value.trim(),
      shipAddr: $('pShipAddr').value.trim(),
      state: $('pState').value || INDIAN_STATES[0],
      group: $('pGroup').value || 'General',
      creditLimit: Number($('pCreditLimit').value) || 0,
      loyalty: Number($('pLoyalty').value) || 0,
      bal,
      lastDate: existing ? (existing.lastDate || DB.today()) : DB.today(),
      custom
    };
    if (editId) {
      const idx = DB.state.parties.findIndex(x => x.id === obj.id);
      if (idx >= 0) DB.state.parties[idx] = obj;
    } else {
      DB.state.parties.unshift(obj);
    }
    DB.save();
    if (this.fromInvoice) {
      this.fromInvoice = false;
      Vouchers.openForm(Vouchers.curType, obj.id);
    } else {
      UI.closeAll();
    }
  },

  deleteParty(pid) {
    const p = DB.firmParties().find(x => x.id === pid);
    if (!p) return;
    const hasTxns = DB.firmTxns().some(t => t.partyId === pid);
    const msg = hasTxns
      ? `Savdhan: "${p.name}" ke naam se bills/entries maujood hain. Kya aap phir bhi is party ko delete karna chahte hain?`
      : `Kya aap party "${p.name}" ko delete karna chahte hain?`;
    if (!confirm(msg)) return;
    DB.state.parties = DB.state.parties.filter(x => x.id !== pid);
    UI.closeAll();
    DB.save();
  },

  showPartyLedger(pid) {
    if (typeof UI !== 'undefined' && typeof UI.openPartyDetails === 'function') {
      UI.openPartyDetails(pid);
      return;
    }
    const p = DB.firmParties().find(x => x.id === pid);
    if (!p) return;
    const txns = DB.firmTxns().filter(t => t.partyId === pid).slice().reverse();
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = p.name;
    const custStr = Object.entries(p.custom || {}).map(([k, v]) => `${k}: <b>${v}</b>`).join(' | ');
    const rows = txns.map(t => `
      <div class="row-item" style="padding:8px 10px" onclick="${t.items ? `Vouchers.viewInvoice(${t.id})` : `Vouchers.editAnyTxn(${t.id})`}">
        <div><b>${t.type} ${t.no ? '#' + t.no : ''}</b><div class="row-sub">${DB.fmtDate(t.date)} ${t.mode ? '&bull; ' + t.mode : ''}</div></div>
        <div class="row-amt">&#8377; ${DB.fmtNum(t.total)}</div>
      </div>`).join('');
    $('utilBody').innerHTML = `
      <div style="background:#f8fafc;padding:10px;border-radius:10px;margin-bottom:10px;font-size:12.5px">
        <div>Phone: <b>${p.phone || '-'}</b> | GSTIN: <b>${p.gstin || '-'}</b> | Group: <b>${p.group || 'General'}</b></div>
        <div style="margin-top:3px">Billing: ${p.addr || '-'} (${p.state}) | Loyalty Pts: <b>${p.loyalty || 0}</b></div>
        ${p.shipAddr ? `<div style="margin-top:3px">Shipping: ${p.shipAddr}</div>` : ''}
        ${custStr ? `<div style="margin-top:3px">${custStr}</div>` : ''}
        <div style="margin-top:6px;font-size:14px">Net Balance: <b class="${p.bal >= 0 ? 'green' : 'orange'}">&#8377; ${DB.fmtNum(Math.abs(p.bal))} (${p.bal >= 0 ? "You'll Get" : "You'll Give"})</b></div>
      </div>
      <div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px;margin-bottom:10px">
        <button class="btn-pill-blue" onclick="Inventory.openPartyForm(false,${p.id})">Edit Party</button>
        <button class="btn-pill-blue" style="background:#dcfce7;color:var(--green)" onclick="Vouchers.openForm('Sale',${p.id})">+ Sale Bill</button>
        <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Inventory.deleteParty(${p.id})">Delete Party</button>
      </div>
      <b style="font-size:12px;color:var(--muted)">PARTY LEDGER / KHATA</b>
      <div style="margin-top:6px">${rows || '<p class="row-sub">Abhi koi entry nahi hai</p>'}</div>
    `;
  },

  populateGodownSelect(selId, selectedVal) {
    const gList = DB.firmGodowns();
    if (!gList.length && DB.activeFirm()) {
      DB.state.godowns.push({ id: Date.now(), firmId: DB.state.activeFirmId, name: 'Main Location' });
    }
    const opts = DB.firmGodowns().map(g => `<option value="${g.name}" ${selectedVal === g.name ? 'selected' : ''}>Godown: ${g.name}</option>`).join('');
    if ($(selId)) $(selId).innerHTML = opts;
  },

  openItemForm(editId = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    UI.openModal('itemModal');
    this.populateCustomGroups();
    if (editId) {
      const it = DB.firmItems().find(x => x.id === editId);
      $('itemModalTitle').textContent = 'Edit Item';
      if ($('iDelModalBtn')) $('iDelModalBtn').style.display = 'block';
      $('iEditId').value = it.id;
      $('iType').value = it.type || 'Goods';
      $('iCode').value = it.code || '';
      $('iName').value = it.name;
      $('iDesc').value = it.desc || '';
      if ($('iVariants')) $('iVariants').value = Array.isArray(it.variants) ? it.variants.map(v => v.name).join(', ') : '';
      $('iHsn').value = it.hsn || '';
      $('iGst').value = it.gst;
      $('iUnit').value = it.unit;
      $('iSecUnit').value = it.secUnit || '';
      $('iConv').value = it.conv || '';
      $('iSaleRate').value = it.saleRate;
      $('iWholeRate').value = it.wholeRate || '';
      $('iPurchRate').value = it.purchRate || '';
      $('iMrp').value = it.mrp || '';
      $('iStock').value = it.stock;
      $('iMinStock').value = it.minStock || '';
      $('iBatch').value = it.batch || '';
      $('iSerial').value = it.serial || '';
      $('iMfg').value = it.mfg || '';
      $('iExp').value = it.exp || '';
      this.populateGodownSelect('iGodown', it.godown);
    } else {
      $('itemModalTitle').textContent = 'Add New Item';
      if ($('iDelModalBtn')) $('iDelModalBtn').style.display = 'none';
      ['iEditId','iCode','iName','iDesc','iVariants','iHsn','iSecUnit','iConv','iSaleRate','iWholeRate','iPurchRate','iMrp','iStock','iMinStock','iBatch','iSerial','iMfg','iExp'].forEach(k => $(k).value = '');
      $('iType').value = 'Goods';
      $('iUnit').value = 'Box';
      $('iGst').value = '5';
      this.populateGodownSelect('iGodown', 'Main Location');
    }
  },

  saveItem() {
    const name = $('iName').value.trim();
    if (!name) return alert('Item Name enter karein');
    const editId = $('iEditId').value;

    const rawVars = $('iVariants') ? $('iVariants').value.trim() : '';
    let variants = [];
    if (rawVars) {
      const oldVars = (editId ? (DB.firmItems().find(x => x.id === Number(editId))?.variants || []) : []);
      const names = rawVars.split(',').map(s => s.trim()).filter(Boolean);
      variants = names.map(vName => {
        const prev = oldVars.find(ov => ov.name.toLowerCase() === vName.toLowerCase());
        return { name: vName, stock: prev ? prev.stock : 0, purchRate: prev && prev.purchRate ? prev.purchRate : (Number($('iPurchRate').value) || 0) };
      });
    }
    const inputStock = Number($('iStock').value) || 0;
    const finalStock = variants.length ? +variants.reduce((s, v) => s + (Number(v.stock) || 0), 0).toFixed(4) : inputStock;

    const obj = {
      id: editId ? Number(editId) : Date.now(),
      firmId: DB.state.activeFirmId,
      type: $('iType').value,
      code: $('iCode').value.trim(),
      name,
      desc: $('iDesc').value.trim(),
      hsn: $('iHsn').value.trim(),
      gst: Number($('iGst').value) || 0,
      unit: $('iUnit').value.trim() || 'Pcs',
      secUnit: $('iSecUnit').value.trim(),
      conv: Number($('iConv').value) || 0,
      saleRate: Number($('iSaleRate').value) || 0,
      wholeRate: Number($('iWholeRate').value) || 0,
      purchRate: Number($('iPurchRate').value) || 0,
      mrp: Number($('iMrp').value) || 0,
      stock: finalStock,
      minStock: Number($('iMinStock').value) || 0,
      batch: $('iBatch').value.trim(),
      serial: $('iSerial').value.trim(),
      mfg: $('iMfg').value,
      exp: $('iExp').value,
      godown: $('iGodown').value || 'Main Location',
      variants
    };
    if (editId) {
      const idx = DB.state.items.findIndex(x => x.id === obj.id);
      if (idx >= 0) DB.state.items[idx] = obj;
    } else {
      DB.state.items.unshift(obj);
    }
    UI.closeAll();
    DB.save();
  },

  deleteItem(iid) {
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it) return;
    const inUse = DB.firmTxns().some(t => (t.items || []).some(l => l.id === iid))
               || DB.firmBoms().some(b => b.fgId === iid || (b.materials || []).some(m => m.itemId === iid));
    const msg = inUse
      ? `Savdhan: "${it.name}" purane bills ya manufacturing formula me use hua hai. Kya aap phir bhi is item ko delete karna chahte hain?`
      : `Kya aap item "${it.name}" ko delete karna chahte hain?`;
    if (!confirm(msg)) return;
    DB.state.items = DB.state.items.filter(x => x.id !== iid);
    UI.closeAll();
    DB.save();
  },

  editVariantStocks(iid) {
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it || !it.variants || !it.variants.length) return;
    $('utilTitle').textContent = `${it.name} — Size Stock & Rate`;
    $('utilBody').innerHTML = `
      <p class="muted" style="font-size:11.5px;margin-bottom:8px">Har size ka current stock (${it.unit}) aur purchase/cost rate (&#8377;) update karein:</p>
      <div style="display:flex;flex-direction:column;gap:6px;margin-bottom:10px">
        ${it.variants.map((v, idx) => `
          <div style="background:#f8fafc;border:1px solid var(--border);border-radius:8px;padding:7px 8px">
            <div style="display:grid;grid-template-columns:1fr 86px 86px;gap:6px;align-items:center">
              <b>Size ${v.name}</b>
              <div><span class="muted" style="font-size:9.5px">Stock</span><input class="inp" id="vStk_${idx}" type="number" step="any" value="${v.stock}" style="margin:0;text-align:right;padding:4px"></div>
              <div><span class="muted" style="font-size:9.5px">Rate (&#8377;)</span><input class="inp" id="vRate_${idx}" type="number" step="any" value="${v.purchRate !== undefined ? v.purchRate : (it.purchRate || 0)}" style="margin:0;text-align:right;padding:4px"></div>
            </div>
            <div style="display:flex;gap:6px;margin-top:6px">
              <button class="btn-pill-blue" style="flex:1;font-size:10.5px;padding:3px 6px;background:#fef3c7;color:#92400e" onclick="Manufacturing.openBomForm(${it.id}, '${v.name}')">Set BOM</button>
              <button class="btn-pill-blue" style="flex:1;font-size:10.5px;padding:3px 6px;background:#e0f2fe;color:#0369a1" onclick="Inventory.saveSingleVariantStock(${it.id}, ${idx})">Adjust</button>
            </div>
          </div>`).join('')}
      </div>
      <button class="btn-full" onclick="Inventory.saveVariantStocks(${it.id})">Save Size Stock &amp; Rates</button>
    `;
  },

  saveVariantStocks(iid) {
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it || !it.variants) return;
    it.variants.forEach((v, idx) => {
      const elS = $('vStk_' + idx);
      const elR = $('vRate_' + idx);
      if (elS) v.stock = Number(elS.value) || 0;
      if (elR) v.purchRate = Number(elR.value) || 0;
    });
    it.stock = +it.variants.reduce((s, v) => s + v.stock, 0).toFixed(4);
    let totVVal = 0, totVQty = 0;
    it.variants.forEach(v => {
      if (v.stock > 0) {
        totVVal += v.stock * (v.purchRate || 0);
        totVQty += v.stock;
      }
    });
    if (totVQty > 0) it.purchRate = +(totVVal / totVQty).toFixed(2);
    DB.save();
    this.showItemDetails(iid);
  },

  saveSingleVariantStock(iid, idx) {
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it || !it.variants || !it.variants[idx]) return;
    const v = it.variants[idx];
    const elS = $('vStk_' + idx);
    const elR = $('vRate_' + idx);
    if (elS) v.stock = Number(elS.value) || 0;
    if (elR) v.purchRate = Number(elR.value) || 0;
    it.stock = +it.variants.reduce((s, x) => s + x.stock, 0).toFixed(4);
    let totVVal = 0, totVQty = 0;
    it.variants.forEach(x => {
      if (x.stock > 0) {
        totVVal += x.stock * (x.purchRate || 0);
        totVQty += x.stock;
      }
    });
    if (totVQty > 0) it.purchRate = +(totVVal / totVQty).toFixed(2);
    DB.save();
    alert(`Size ${v.name} stock adjusted: ${v.stock} ${it.unit} @ Rs.${v.purchRate || 0}`);
    this.editVariantStocks(iid);
  },

  showItemDetails(iid) {
    if (typeof UI !== 'undefined' && typeof UI.openItemDetails === 'function') {
      UI.openItemDetails(iid);
      return;
    }
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it) return;
    const logs = [];
    DB.firmProds().forEach(p => {
      if (p.fgId === iid) {
        logs.push({ date: p.date, title: 'Manufacturing', qtyTxt: `+${p.producedQty} ${it.unit}`, amt: p.totalCost, prodId: p.id });
      }
      (p.consumed || []).forEach(c => {
        if (c.itemId === iid) logs.push({ date: p.date, title: `Used in ${p.fgName}`, qtyTxt: `-${c.qty} ${it.unit}`, amt: c.cost, prodId: p.id });
      });
    });
    DB.firmTxns().forEach(t => {
      (t.items || []).forEach(l => {
        if (l.id === iid) {
          logs.push({ date: t.date, title: `${t.type} #${t.no} (${t.partyName})`, qtyTxt: `${l.qty} ${l.unit}`, amt: l.total, txnId: t.id });
        }
      });
    });

    let stockVal = +(it.stock * (it.purchRate || it.saleRate || 0)).toFixed(2);
    let displayCost = it.purchRate || 0;
    if (it.variants && it.variants.length) {
      let vTotalVal = 0;
      let vTotalPosQty = 0;
      it.variants.forEach(v => {
        const vr = v.purchRate !== undefined ? Number(v.purchRate) : (it.purchRate || it.saleRate || 0);
        vTotalVal += (Number(v.stock) || 0) * vr;
        if ((Number(v.stock) || 0) > 0) vTotalPosQty += Number(v.stock);
      });
      stockVal = +vTotalVal.toFixed(2);
      if (vTotalPosQty > 0) displayCost = +(vTotalVal / vTotalPosQty).toFixed(2);
    }
    UI.openModal('utilModal');
    $('utilTitle').textContent = 'Item Details';
    $('utilBody').innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px">
        <b style="font-size:15px">${it.name}</b>
        <div style="display:flex;gap:5px">
          <button class="btn-pill-blue" style="background:#fef3c7;color:#92400e" onclick="Manufacturing.openBomForm(${it.id})">BOM</button>
          <button class="btn-pill-blue" onclick="Inventory.openItemForm(${it.id})">Edit</button>
          <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Inventory.deleteItem(${it.id})">Delete</button>
        </div>
      </div>
      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:10px;padding:10px;margin-bottom:10px;font-size:12px">
        <div style="display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-bottom:8px">
          <div><span class="muted">Sale Price</span><br><b>&#8377; ${it.saleRate}</b></div>
          <div><span class="muted">Wholesale</span><br><b>&#8377; ${it.wholeRate || it.saleRate}</b></div>
          <div><span class="muted">In Stock</span><br><b class="green">${Number(it.stock.toFixed(3))} ${it.unit}</b></div>
        </div>
        <div style="display:grid;grid-template-columns:repeat(2,1fr);gap:8px">
          <div><span class="muted">Stock Value</span><br><b>&#8377; ${DB.fmtNum(stockVal)}</b></div>
          <div><span class="muted">MFG / Cost Price</span><br><b>&#8377; ${displayCost}</b></div>
        </div>
      </div>
      ${it.variants && it.variants.length ? `
        <div style="background:#eff6ff;border:1px solid #bfdbfe;border-radius:10px;padding:8px;margin-bottom:10px">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">
            <b style="font-size:12px;color:#1e40af">Size-Wise Stock (${it.variants.length} Sizes)</b>
            <button class="btn-pill-blue" style="font-size:10.5px;padding:3px 8px;background:var(--blue);color:#fff" onclick="Inventory.editVariantStocks(${it.id})">Edit Size Stock</button>
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:5px">
            ${it.variants.map(v => `<span style="font-size:11px;padding:3px 8px;border-radius:6px;background:#fff;border:1px solid #cbd5e1">Size <b>${v.name}</b>: <b class="${v.stock<0?'red':'green'}">${Number(v.stock.toFixed(2))}</b>${v.purchRate ? ` <span class="muted">(@&#8377;${v.purchRate})</span>` : ''}</span>`).join('')}
          </div>
        </div>` : ''}
      <b style="font-size:12px;color:var(--muted)">STOCK TRANSACTIONS (TAP TO OPEN/EDIT)</b>
      <div style="margin:6px 0 12px;max-height:220px;overflow-y:auto">
        ${logs.slice().reverse().map(l => {
          const act = l.txnId ? `Vouchers.viewInvoice(${l.txnId})` : (l.prodId ? `Manufacturing.openProduceModal(null,${it.id},${l.prodId})` : '');
          return `<div class="row-item" style="padding:8px 10px" onclick="${act}">
            <div><b>${l.title}</b><div class="row-sub">${DB.fmtDate(l.date)}</div></div>
            <div><div class="row-amt">${l.qtyTxt}</div><div class="row-tag muted">&#8377; ${DB.fmtNum(l.amt)}</div></div>
          </div>`;
        }).join('') || '<p class="row-sub">Abhi koi stock movement nahi hui.</p>'}
      </div>
      <div class="grid2">
        <button class="btn-full" style="border-radius:22px" onclick="Inventory.openStockAdj(${it.id})">Adjust Stock</button>
        <button class="btn-full" style="background:var(--red);border-radius:22px" onclick="Manufacturing.openProduceModal(null,${it.id})">Manufacture</button>
      </div>
    `;
  },

  openStockAdj(preItemId = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const items = DB.firmItems();
    if (!items.length) return alert('Pehle kam se kam 1 item add karein');
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Stock Adjustment (Damage / Add)';
    $('utilBody').innerHTML = `
      <select class="inp" id="adjItem">${items.map(i => `<option value="${i.id}" ${preItemId===i.id?'selected':''}>${i.name} (Current: ${i.stock} ${i.unit})</option>`).join('')}</select>
      <div class="grid2">
        <select class="inp" id="adjType"><option value="add">Add Stock (+)</option><option value="reduce">Reduce / Damage (-)</option></select>
        <input class="inp" id="adjQty" type="number" step="any" placeholder="Quantity">
      </div>
      <input class="inp" id="adjNote" placeholder="Reason (e.g. Physical Count / Damage)">
      <button class="btn-full" onclick="Inventory.saveStockAdj()">Update Stock</button>
    `;
  },

  saveStockAdj() {
    const id = Number($('adjItem').value);
    const qty = Number($('adjQty').value) || 0;
    if (qty <= 0) return alert('Valid quantity daalein');
    const it = DB.firmItems().find(x => x.id === id);
    if (it) it.stock = +(it.stock + ($('adjType').value === 'add' ? qty : -qty)).toFixed(4);
    UI.closeAll();
    DB.save();
  },

  openGodownManager() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const gList = DB.firmGodowns();
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Multi-Godown & Stock Transfer';
    $('utilBody').innerHTML = `
      <div style="display:flex;gap:6px;margin-bottom:10px">
        <input class="inp" id="newGodownName" placeholder="New Godown / Warehouse Name" style="margin:0">
        <button class="btn-pill-blue" onclick="Inventory.addGodown()">+ Add</button>
      </div>
      ${gList.map(g => {
        const cnt = DB.firmItems().filter(i => (i.godown || 'Main Location') === g.name).length;
        return `<div class="row-item"><b>${g.name}</b><span class="muted" style="font-size:12px">${cnt} Items</span></div>`;
      }).join('')}
      <button class="btn-full" style="margin-top:10px" onclick="Inventory.openTransferModal()">Transfer Stock Between Godowns</button>
    `;
  },

  addGodown() {
    const name = $('newGodownName').value.trim();
    if (!name) return;
    DB.state.godowns.push({ id: Date.now(), firmId: DB.state.activeFirmId, name });
    DB.save();
    this.openGodownManager();
  },

  openTransferModal() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const items = DB.firmItems();
    const gList = DB.firmGodowns();
    if (!items.length) return alert('Pehle items add karein');
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Godown Stock Transfer';
    const gOpts = gList.map(g => `<option value="${g.name}">${g.name}</option>`).join('');
    $('utilBody').innerHTML = `
      <select class="inp" id="trfItem">${items.map(i => `<option value="${i.id}">${i.name} (${i.stock} ${i.unit} @ ${i.godown || 'Main'})</option>`).join('')}</select>
      <div class="grid2">
        <select class="inp" id="trfFrom">${gOpts}</select>
        <select class="inp" id="trfTo">${gOpts}</select>
      </div>
      <input class="inp" id="trfQty" type="number" placeholder="Transfer Quantity">
      <button class="btn-full" onclick="Inventory.saveTransfer()">Record Stock Transfer</button>
    `;
  },

  saveTransfer() {
    const id = Number($('trfItem').value);
    const from = $('trfFrom').value;
    const to = $('trfTo').value;
    const qty = Number($('trfQty').value) || 0;
    if (qty <= 0 || from === to) return alert('Alag godown aur valid quantity chunein');
    const it = DB.firmItems().find(x => x.id === id);
    if (it) {
      it.godown = to;
      DB.state.transfers.push({ id: Date.now(), firmId: DB.state.activeFirmId, itemName: it.name, from, to, qty, date: DB.today() });
    }
    UI.closeAll();
    DB.save();
    alert('Godown transfer updated!');
  }
};
