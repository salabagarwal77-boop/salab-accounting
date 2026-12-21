const Manufacturing = {
  bomMats: [],
  bomExtraCosts: [],
  prodMats: [],
  prodExtraCosts: [],

  // AUTO-MANUFACTURE ON SALE (BACKFLUSHING — SINGLE ITEMS & SIZE VARIANTS)
  autoManufactureForSale(saleTxn, mode) {
    if (!saleTxn || saleTxn.type !== 'Sale' || mode === 'off') return;
    const boms = DB.firmBoms();
    if (!boms.length) return;
    const producedMsgs = [];
    const missingBomMsgs = [];

    const runBomForQty = (fg, bom, qtyToMfg, line, variantName = '') => {
      if (!bom) { if (qtyToMfg > 0) missingBomMsgs.push(`${fg.name}${variantName ? ' (Size ' + variantName + ')' : ''}`); return; }
      if (qtyToMfg <= 0) return;
      const factor = qtyToMfg / (bom.outQty || 1);
      let rmCost = 0;
      const consumed = bom.materials.map(m => {
        const req = +(m.qty * factor).toFixed(4);
        const rm = DB.firmItems().find(x => x.id === m.itemId);
        let rate = rm ? (rm.purchRate || rm.saleRate || m.rate || 0) : (m.rate || 0);
        if (rm && m.variantName && Array.isArray(rm.variants)) {
          const vObj = rm.variants.find(v => v.name === m.variantName);
          if (vObj) {
            if (vObj.purchRate > 0) rate = vObj.purchRate;
            vObj.stock = +(vObj.stock - req).toFixed(4);
          }
        }
        const c = +(req * rate).toFixed(2);
        rmCost += c;
        if (rm) rm.stock = +(rm.stock - req).toFixed(4);
        return { itemId: m.itemId, variantName: m.variantName || '', name: m.name, unit: m.unit, qty: req, rate, cost: c };
      });

      const extraList = (bom.extraList || []).map(e => ({ name: e.name, amt: +(e.amt * factor).toFixed(2) }));
      const exCost = +extraList.reduce((s, e) => s + e.amt, 0).toFixed(2);
      const totalCost = +(rmCost + exCost).toFixed(2);
      const unitCost = +(totalCost / qtyToMfg).toFixed(2);

      if (variantName && Array.isArray(fg.variants)) {
        const vObj = fg.variants.find(v => v.name === variantName);
        if (vObj) vObj.stock = +(vObj.stock + qtyToMfg).toFixed(4);
      }
      fg.stock = +(fg.stock + qtyToMfg).toFixed(4);
      fg.purchRate = unitCost;
      line.costPrice = unitCost * (line.convFactor || 1);

      const newProdId = Date.now() + Math.floor(Math.random() * 99999);
      DB.state.productions.push({
        id: newProdId,
        firmId: DB.state.activeFirmId,
        linkedSaleId: saleTxn.id,
        fgId: fg.id,
        fgName: variantName ? `${fg.name} (Size ${variantName})` : fg.name,
        variantName,
        fgUnit: fg.unit,
        producedQty: qtyToMfg,
        totalCost,
        unitCost,
        consumed,
        extraList,
        date: saleTxn.date
      });
      producedMsgs.push(`${fg.name}${variantName ? ' (Size ' + variantName + ')' : ''}: +${qtyToMfg} ${fg.unit}`);
      // Auto-record BOM extra costs (Labour/Packing) in Cash/Bank Expense ledger
      (extraList || []).forEach(e => {
        if (e.amt > 0) {
          const orig = (bom.extraList || []).find(oe => oe.name === e.name) || {};
          const mode = orig.mode || 'Cash';
          DB.state.txns.push({
            id: Date.now() + Math.floor(Math.random() * 999999),
            firmId: DB.state.activeFirmId,
            linkedProdId: newProdId,
            type: 'Expense',
            cat: 'Manufacturing / Labour',
            itemName: `${e.name} (${fg.name})`,
            partyName: 'Manufacturing Expense',
            date: saleTxn.date,
            total: e.amt,
            mode,
            note: `Auto-posted from production of ${qtyToMfg} ${fg.unit}`
          });
        }
      });
    };

    (saleTxn.items || []).forEach(line => {
      const fg = DB.firmItems().find(x => x.id === line.id);
      if (!fg) return;
      const conv = line.convFactor || 1;

      if (Array.isArray(line.variantBreakdown) && line.variantBreakdown.length) {
        line.variantBreakdown.forEach(vb => {
          const soldQty = +(vb.qty * conv).toFixed(4);
          const vObj = (fg.variants || []).find(v => v.name === vb.name);
          const avail = vObj ? vObj.stock : 0;
          const qtyToMfg = mode === 'shortage' ? (avail >= soldQty ? 0 : +(soldQty - Math.max(0, avail)).toFixed(4)) : soldQty;
          const bom = boms.find(b => Number(b.fgId) === Number(fg.id) && (b.variantName || '').trim().toLowerCase() === String(vb.name || '').trim().toLowerCase()) || boms.find(b => Number(b.fgId) === Number(fg.id) && !(b.variantName || '').trim());
          runBomForQty(fg, bom, qtyToMfg, line, vb.name);
        });
      } else {
        const bom = boms.find(b => Number(b.fgId) === Number(fg.id) && !(b.variantName || '').trim()) || boms.find(b => Number(b.fgId) === Number(fg.id));
        const soldPrimaryQty = +(line.qty * conv).toFixed(4);
        const qtyToMfg = mode === 'shortage' ? (fg.stock >= soldPrimaryQty ? 0 : +(soldPrimaryQty - Math.max(0, fg.stock)).toFixed(4)) : soldPrimaryQty;
        runBomForQty(fg, bom, qtyToMfg, line, '');
      }
    });
    if (producedMsgs.length || missingBomMsgs.length) {
      let msg = '';
      if (producedMsgs.length) msg += 'Auto-Manufacturing Done:\n- ' + producedMsgs.join('\n- ');
      if (missingBomMsgs.length) msg += (msg ? '\n\n' : '') + 'BOM Not Found (Skipped):\n- ' + missingBomMsgs.join('\n- ');
      alert(msg);
    }
  },

  revertAutoProductionForSale(saleId) {
    const linked = DB.state.productions.filter(p => p.linkedSaleId === saleId);
    linked.forEach(p => this.revertProductionStock(p));
    DB.state.productions = DB.state.productions.filter(p => p.linkedSaleId !== saleId);
  },

  openManager() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const boms = DB.firmBoms();
    const prods = DB.firmProds().slice().reverse();
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Manufacturing & BOM';
    $('utilBody').innerHTML = `
      <div class="grid2" style="margin-bottom:12px">
        <button class="btn-full" onclick="Manufacturing.openBomForm()">+ Setup Item Formula</button>
        <button class="btn-full" style="background:var(--green)" onclick="Manufacturing.openProduceModal()">Manufacture Item</button>
      </div>
      <b style="font-size:12px;color:var(--muted)">ITEM MANUFACTURING FORMULAS (TAP TO EDIT)</b>
      <div style="margin:6px 0 12px">
        ${boms.map(b => {
          const cleanName = (b.fgName || '').replace(/\s*\(Size\s+[^)]+\)\s*$/i, '').trim();
          const dispName = b.variantName ? `${cleanName} (Size ${b.variantName})` : (b.fgName || cleanName);
          const safeVar = String(b.variantName || '').replace(/'/g, "");
          return `
          <div class="row-item" onclick="Manufacturing.openBomForm(${b.fgId}, '${safeVar}')">
            <div>
              <b>${dispName}</b> (For ${b.outQty} ${b.fgUnit})
              <div class="row-sub">Raw Materials: ${(b.materials||[]).length} | Extra Costs: ${(b.extraList||[]).length}</div>
            </div>
            <div style="display:flex;gap:4px;flex-shrink:0">
              <button class="btn-pill-blue" onclick="event.stopPropagation();Manufacturing.openBomForm(${b.fgId}, '${safeVar}')">Edit</button>
              <button class="btn-pill-blue" style="background:#dcfce7;color:var(--green)" onclick="event.stopPropagation();Manufacturing.openProduceModal(${b.id})">Produce</button>
              <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="event.stopPropagation();Manufacturing.deleteBom(${b.id})">Del</button>
            </div>
          </div>`;
        }).join('') || '<p class="row-sub">Abhi kisi item ka manufacturing formula set nahi hai.</p>'}
      </div>
      <b style="font-size:12px;color:var(--muted)">PRODUCTION HISTORY (TAP TO EDIT / DELETE)</b>
      <div style="margin-top:6px">
        ${prods.map(p => `
          <div class="row-item" onclick="Manufacturing.openProduceModal(null,null,${p.id})">
            <div><b>${p.fgName} (+${p.producedQty} ${p.fgUnit})</b><div class="row-sub">${DB.fmtDate(p.date)} &bull; Unit Mfg Cost: &#8377;${p.unitCost}</div></div>
            <div class="row-amt green">&#8377;${DB.fmtNum(p.totalCost)}</div>
          </div>`).join('') || '<p class="row-sub">Abhi koi manufacturing entry nahi hui.</p>'}
      </div>
    `;
  },

  // FULL FREEDOM BOM FORMULA SETUP (PER ITEM, MULTIPLE RAW MATERIALS + MULTIPLE ADDITIONAL COSTS, EDITABLE)
  openBomForm(preFgId = null, preVar = '') {
    const items = DB.firmItems();
    if (!items.length) return alert('Pehle Items tab me Finished Product aur Raw Materials add karein');
    const fgId = preFgId ? Number(preFgId) : null;
    const fgItem = fgId ? items.find(x => Number(x.id) === Number(fgId)) : null;
    const hasVars = fgItem && Array.isArray(fgItem.variants) && fgItem.variants.length > 0;
    const variantName = hasVars ? (preVar || fgItem.variants[0].name) : '';
    const existing = fgId ? DB.firmBoms().find(b => Number(b.fgId) === Number(fgId) && (b.variantName || '').trim().toLowerCase() === variantName.trim().toLowerCase()) : null;

    this.bomMats = existing ? JSON.parse(JSON.stringify(existing.materials)) : [];
    this.bomExtraCosts = existing && existing.extraList ? JSON.parse(JSON.stringify(existing.extraList)) : [];

    UI.openModal('utilModal');
    $('utilTitle').textContent = existing ? 'Edit Item Manufacturing Formula' : 'Setup Item Manufacturing Formula';
    const fgOpts = `<option value="" ${!fgId?'selected':''}>-- Select Finished Product --</option>` + items.map(i => `<option value="${i.id}" ${Number(fgId)===Number(i.id)?'selected':''}>${i.name} (${i.unit})</option>`).join('');
    const rmOpts = items.map(i => `<option value="${i.id}">${i.name} (${i.unit} @ Rs.${i.purchRate||i.saleRate||0})</option>`).join('');

    $('utilBody').innerHTML = `
      <label class="muted" style="font-size:11px">Select Finished Product (Change item to load its formula)</label>
      <select class="inp" id="bomFg" onchange="Manufacturing.openBomForm(this.value ? Number(this.value) : null)">${fgOpts}</select>
      ${hasVars ? `
        <div style="background:#eff6ff;border:1px solid #bfdbfe;border-radius:8px;padding:7px;margin-bottom:6px">
          <label style="font-size:11px;font-weight:700;color:#1e40af;display:block;margin-bottom:3px">Select Size / Variant (Jis Size ka Formula Banana Hai)</label>
          <select class="inp" id="bomVarSel" style="margin:0" onchange="Manufacturing.openBomForm(${fgId}, this.value)">

            ${fgItem.variants.map(v => `<option value="${v.name}" ${variantName===v.name?'selected':''}>Size: ${v.name}</option>`).join('')}
          </select>
        </div>` : '<input type="hidden" id="bomVarSel" value="">'}
      <div class="grid2">
        <div><label class="muted" style="font-size:10px">Formula Base Output Qty</label><input class="inp" id="bomOutQty" type="number" step="any" value="${existing ? existing.outQty : 1}"></div>
        <div style="padding-top:18px;font-size:11.5px;color:var(--muted)">e.g. For 1 Dzn or 1 Box</div>
      </div>

      <div style="font-size:12px;font-weight:700;margin:6px 0 4px;color:var(--blue)">RAW MATERIALS REQUIRED</div>
      <div style="display:flex;gap:5px;margin-bottom:4px">
        <select class="inp" id="bomRmSel" style="margin:0;flex:2" onchange="Manufacturing.onBomRmChange()">${rmOpts}</select>
        <input class="inp" id="bomRmQty" type="number" step="any" placeholder="Qty (e.g. 0.35)" style="margin:0;flex:1">
        <button class="btn-pill-blue" onclick="Manufacturing.addBomMat()">+ Add</button>
      </div>
      <div id="bomRmVarWrap" style="display:none;margin-bottom:6px">
        <select class="inp" id="bomRmVarSel" style="margin:0;border-color:var(--blue);font-weight:600"></select>
      </div>
      <div id="bomMatList" class="lines-box"></div>

      <div style="font-size:12px;font-weight:700;margin:8px 0 4px;color:var(--blue)">ADDITIONAL COSTS (LABOUR / PACKAGING / OTHER)</div>
      <div style="display:flex;gap:4px;margin-bottom:6px">
        <input class="inp" id="bomExName" placeholder="e.g. Labour Charge" style="margin:0;flex:2">
        <input class="inp" id="bomExAmt" type="number" step="any" placeholder="&#8377;" style="margin:0;flex:1">
        <select class="inp" id="bomExMode" style="margin:0;width:82px;padding:6px">
          <option value="Cash">Cash</option>
          <option value="Bank / UPI">Bank</option>
        </select>
        <button class="btn-pill-blue" onclick="Manufacturing.addBomExtra()">+ Add</button>
      </div>
      <div id="bomExList" class="lines-box"></div>

      <div style="display:flex;gap:8px">
        ${existing ? `<button class="btn-full" style="background:var(--red)" onclick="Manufacturing.deleteBom(${existing.id})">Delete Formula</button>` : ''}
        <div id="bomLiveCostSummary" style="background:#eff6ff;border:1px solid #bfdbfe;border-radius:8px;padding:8px 10px;margin:8px 0;font-size:12px"></div>
      <button class="btn-full" onclick="Manufacturing.saveBom()">Save Manufacturing Formula</button>
      </div>
    `;
    this.onBomRmChange();
    this.renderBomLists();
  },

  onBomRmChange() {
    const id = Number($('bomRmSel')?.value);
    const it = DB.firmItems().find(x => x.id === id);
    const wrap = $('bomRmVarWrap');
    const sel = $('bomRmVarSel');
    if (!wrap || !sel) return;
    if (it && Array.isArray(it.variants) && it.variants.length) {
      wrap.style.display = 'block';
      sel.innerHTML = it.variants.map(v => {
        const r = v.purchRate || it.purchRate || it.saleRate || 0;
        return `<option value="${v.name}">Size: ${v.name} (Stk: ${Number(v.stock.toFixed(1))} | Rate: Rs.${r})</option>`;
      }).join('');
    } else {
      wrap.style.display = 'none';
      sel.innerHTML = '';
    }
  },

  addBomMat() {
    const id = Number($('bomRmSel').value);
    const qty = Number($('bomRmQty').value) || 0;
    if (qty <= 0) return alert('Raw material quantity daalein');
    const it = DB.firmItems().find(x => x.id === id);
    if (!it) return;
    const rmVarName = ($('bomRmVarSel') && $('bomRmVarWrap') && $('bomRmVarWrap').style.display !== 'none') ? $('bomRmVarSel').value : '';
    let rmRate = it.purchRate || it.saleRate || 0;
    let displayName = it.name;
    if (rmVarName && Array.isArray(it.variants)) {
      const vObj = it.variants.find(v => v.name === rmVarName);
      if (vObj && vObj.purchRate > 0) rmRate = vObj.purchRate;
      displayName = `${it.name} (Size ${rmVarName})`;
    }
    this.bomMats.push({ itemId: it.id, variantName: rmVarName, name: displayName, unit: it.unit, qty, rate: rmRate });
    $('bomRmQty').value = '';
    this.renderBomLists();
  },

  addBomExtra() {
    const name = $('bomExName').value.trim();
    const amt = Number($('bomExAmt').value) || 0;
    const mode = $('bomExMode') ? $('bomExMode').value : 'Cash';
    if (!name || amt <= 0) return alert('Charge name aur amount daalein');
    this.bomExtraCosts.push({ name, amt, mode });
    $('bomExName').value = '';
    $('bomExAmt').value = '';
    this.renderBomLists();
  },

  renderBomLists() {
    $('bomMatList').innerHTML = this.bomMats.map((m, idx) => `
      <div style="display:flex;justify-content:space-between;align-items:center;padding:4px 0;border-bottom:1px dashed #ddd">
        <span><b>${m.name}</b> (${m.qty} ${m.unit})</span>
        <span>&#8377;${(m.qty * m.rate).toFixed(2)} <b style="color:red;cursor:pointer;margin-left:6px" onclick="Manufacturing.bomMats.splice(${idx},1);Manufacturing.renderBomLists()">&times;</b></span>
      </div>`).join('') || '<span class="muted">Raw materials add karein</span>';

    $('bomExList').innerHTML = this.bomExtraCosts.map((e, idx) => `
      <div style="display:flex;justify-content:space-between;align-items:center;padding:4px 0;border-bottom:1px dashed #ddd">
        <span>${e.name}</span>
        <span>&#8377;${e.amt} <b style="color:red;cursor:pointer;margin-left:6px" onclick="Manufacturing.bomExtraCosts.splice(${idx},1);Manufacturing.renderBomLists()">&times;</b></span>
      </div>`).join('') || '<span class="muted">Labour / Packaging charges add karein (optional)</span>';

    const sumEl = $('bomLiveCostSummary');
    if (sumEl) {
      const matTot = this.bomMats.reduce((s, m) => s + ((Number(m.qty) || 0) * (Number(m.rate) || 0)), 0);
      const exTot = this.bomExtraCosts.reduce((s, e) => s + (Number(e.amt) || 0), 0);
      const outQtyEl = $('bomOutQty');
      const outQty = (outQtyEl && Number(outQtyEl.value) > 0) ? Number(outQtyEl.value) : 1;
      const grand = matTot + exTot;
      sumEl.innerHTML = `<div style="display:flex;justify-content:space-between"><span>Raw Materials:</span><b>&#8377;${matTot.toFixed(2)}</b></div>`
        + `<div style="display:flex;justify-content:space-between"><span>Extra Costs (Labour/Pack):</span><b>&#8377;${exTot.toFixed(2)}</b></div>`
        + `<div style="display:flex;justify-content:space-between;border-top:1px dashed #93c5fd;margin-top:4px;padding-top:4px;color:var(--blue)"><b>Total Cost (for ${outQty} unit):</b><b>&#8377;${grand.toFixed(2)} (&#8377;${(grand / outQty).toFixed(2)}/unit)</b></div>`;
    }
  },

  deleteBom(id) {
    if (!confirm('Is formula ko delete karein?')) return;
    DB.state.boms = DB.state.boms.filter(b => Number(b.id) !== Number(id));
    DB.save();
    this.openManager();
  },

  saveBom() {
    const fgId = Number($('bomFg').value);
    if (!fgId) return alert('Pehle Finished Product select karein');
    const fg = DB.firmItems().find(x => Number(x.id) === fgId);
    if (!fg) return alert('Selected item nahi mila');
    const outQty = Number($('bomOutQty').value) || 1;
    if (!this.bomMats.length) return alert('Kam se kam 1 Raw Material add karein');
    const variantName = ($('bomVarSel') && $('bomVarSel').value) ? $('bomVarSel').value : '';

    const bomObj = {
      id: Date.now(),
      firmId: DB.state.activeFirmId,
      fgId: Number(fgId),
      fgName: variantName ? `${fg.name} (Size ${variantName})` : fg.name,
      variantName,
      fgUnit: fg.unit,
      outQty,
      materials: JSON.parse(JSON.stringify(this.bomMats)),
      extraList: JSON.parse(JSON.stringify(this.bomExtraCosts))
    };

    const idx = DB.state.boms.findIndex(b => Number(b.firmId) === Number(DB.state.activeFirmId) && Number(b.fgId) === Number(fgId) && (b.variantName || '').trim().toLowerCase() === variantName.trim().toLowerCase());
    if (idx >= 0 && !confirm(`Is item${variantName ? ' (Size: ' + variantName + ')' : ''} ka BOM pehle se bana hai. Purane BOM ko update karein?`)) return;
    if (idx >= 0) {
      bomObj.id = DB.state.boms[idx].id;
      DB.state.boms[idx] = bomObj;
    } else {
      DB.state.boms.unshift(bomObj);
    }
    DB.save();
    this.openManager();
  },

  openProduceModal(preBomId = null, preFgId = null, editProdId = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const items = DB.firmItems();
    if (!items.length) return alert('Pehle items add karein');

    let editProd = editProdId ? DB.firmProds().find(x => x.id === editProdId) : null;
    let fgId = editProd ? editProd.fgId : preFgId;
    if (!fgId && preBomId) {
      const b = DB.firmBoms().find(x => x.id === preBomId);
      if (b) fgId = b.fgId;
    }
    fgId = fgId ? Number(fgId) : null;

    let bomFromId = preBomId ? DB.firmBoms().find(b => Number(b.id) === Number(preBomId)) : null;
    if (bomFromId && !preFgId && !editProd) fgId = Number(bomFromId.fgId);
    const fgItem = fgId ? items.find(x => Number(x.id) === Number(fgId)) : null;
    const hasVars = fgItem && Array.isArray(fgItem.variants) && fgItem.variants.length > 0;
    const preVar = (arguments[3] !== undefined && arguments[3] !== '') ? arguments[3] : (bomFromId && bomFromId.variantName ? bomFromId.variantName : (hasVars ? fgItem.variants[0].name : ''));
    const variantName = editProd ? (editProd.variantName || '') : (hasVars ? preVar : '');
    const bom = bomFromId
             || (fgId ? DB.firmBoms().find(b => Number(b.fgId) === Number(fgId) && (b.variantName || '').trim().toLowerCase() === variantName.trim().toLowerCase()) : null);
    const baseRatio = bom ? (bom.outQty || 1) : 1;
    const initQty = editProd ? editProd.producedQty : baseRatio;

    if (editProd) {
      this.prodMats = JSON.parse(JSON.stringify(editProd.consumed || []));
      this.prodExtraCosts = JSON.parse(JSON.stringify(editProd.extraList || []));
    } else if (bom) {
      this.prodMats = bom.materials.map(m => {
        const it = items.find(x => x.id === m.itemId);
        const rate = it ? (it.purchRate || it.saleRate || m.rate || 0) : (m.rate || 0);
        return { itemId: m.itemId, name: m.name, unit: m.unit, perBatchQty: m.qty, qty: m.qty, rate };
      });
      this.prodExtraCosts = (bom.extraList || []).map(e => ({ name: e.name, perBatchAmt: e.amt, amt: e.amt }));
    } else {
      this.prodMats = [];
      this.prodExtraCosts = [];
    }

    UI.openModal('utilModal');
    $('utilTitle').textContent = editProd ? 'Edit Manufacturing Entry' : 'Manufacture Product';
    const fgOpts = `<option value="" ${!fgId?'selected':''}>-- Select Finished Product --</option>` + items.map(i => `<option value="${i.id}" ${Number(fgId)===Number(i.id)?'selected':''}>${i.name} (${i.unit})</option>`).join('');
    const rmOpts = items.map(i => `<option value="${i.id}">${i.name} (${i.unit})</option>`).join('');

    $('utilBody').innerHTML = `
      <input type="hidden" id="prodEditId" value="${editProd ? editProd.id : ''}">
      <input type="hidden" id="prodBaseOut" value="${baseRatio}">
      <label class="muted" style="font-size:11px">Finished Product</label>
      <select class="inp" id="prodFgSel" onchange="Manufacturing.openProduceModal(null, this.value ? Number(this.value) : null)">${fgOpts}</select>
      ${hasVars ? `
        <div style="background:#eff6ff;border:1px solid #bfdbfe;border-radius:8px;padding:7px;margin-bottom:6px">
          <label style="font-size:11px;font-weight:700;color:#1e40af;display:block;margin-bottom:3px">Select Size / Variant (Produce)</label>
          <select class="inp" id="prodVarSel" style="margin:0" onchange="Manufacturing.openProduceModal(null, ${fgId}, null, this.value)">

            ${fgItem.variants.map(v => `<option value="${v.name}" ${variantName===v.name?'selected':''}>Size: ${v.name}</option>`).join('')}
          </select>
        </div>` : '<input type="hidden" id="prodVarSel" value="">'}
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Manufacturing Quantity *</label>
          <input class="inp" id="prodQty" type="number" step="any" value="${initQty}" oninput="Manufacturing.scaleByQty()">
        </div>
        <div>
          <label class="muted" style="font-size:11px">Date</label>
          <input class="inp" id="prodDate" type="date" value="${editProd ? editProd.date : DB.today()}">
        </div>
      </div>

      <div id="prodCostBanner" style="background:#fff7ed;border:1px solid #fed7aa;padding:9px;border-radius:8px;font-size:12px;margin-bottom:9px;text-align:center"></div>

      <div style="font-size:12px;font-weight:700;color:var(--blue);margin-bottom:4px">RAW MATERIALS (EDIT QTY / RATE OR ADD MORE)</div>
      <div style="display:flex;gap:5px;margin-bottom:6px">
        <select class="inp" id="pmAddSel" style="margin:0;flex:2">${rmOpts}</select>
        <input class="inp" id="pmAddQty" type="number" step="any" placeholder="Qty" style="margin:0;flex:1">
        <button class="btn-pill-blue" onclick="Manufacturing.addProdMat()">+ Add</button>
      </div>
      <div id="prodMatsWrap" style="margin-bottom:8px"></div>

      <div style="font-size:12px;font-weight:700;color:var(--blue);margin-bottom:4px">ADDITIONAL COSTS (LABOUR / PACKAGING / OTHER)</div>
      <div style="display:flex;gap:5px;margin-bottom:6px">
        <input class="inp" id="peAddName" placeholder="Charge Name" style="margin:0;flex:2">
        <input class="inp" id="peAddAmt" type="number" step="any" placeholder="Cost (&#8377;)" style="margin:0;flex:1">
        <button class="btn-pill-blue" onclick="Manufacturing.addProdExtra()">+ Add</button>
      </div>
      <div id="prodExtraWrap" style="margin-bottom:10px"></div>

      <div style="display:flex;gap:8px">
        ${editProd ? `<button class="btn-full" style="background:var(--red)" onclick="Manufacturing.deleteProduction(${editProd.id})">Delete Entry</button>` : ''}
        <button class="btn-full" style="background:var(--blue)" onclick="Manufacturing.executeProduction()">${editProd ? 'Update Manufacturing' : 'Manufacture & Update Stock'}</button>
      </div>
    `;
    this.renderProdEditor();
  },

  scaleByQty() {
    const qty = Number($('prodQty').value) || 0;
    const base = Number($('prodBaseOut').value) || 1;
    const factor = qty / base;
    this.prodMats.forEach(m => { if (m.perBatchQty) m.qty = +(m.perBatchQty * factor).toFixed(4); });
    this.prodExtraCosts.forEach(e => { if (e.perBatchAmt) e.amt = +(e.perBatchAmt * factor).toFixed(2); });
    this.renderProdEditor();
  },

  addProdMat() {
    const id = Number($('pmAddSel').value);
    const qty = Number($('pmAddQty').value) || 0;
    if (qty <= 0) return alert('Quantity daalein');
    const it = DB.firmItems().find(x => x.id === id);
    if (!it) return;
    this.prodMats.push({ itemId: it.id, name: it.name, unit: it.unit, qty, rate: it.purchRate || it.saleRate || 0 });
    $('pmAddQty').value = '';
    this.renderProdEditor();
  },

  addProdExtra() {
    const name = $('peAddName').value.trim();
    const amt = Number($('peAddAmt').value) || 0;
    if (!name || amt <= 0) return alert('Charge name aur cost daalein');
    this.prodExtraCosts.push({ name, amt });
    $('peAddName').value = '';
    $('peAddAmt').value = '';
    this.renderProdEditor();
  },

  renderProdEditor() {
    let rmTotal = 0;
    $('prodMatsWrap').innerHTML = this.prodMats.map((m, i) => {
      const est = +(m.qty * m.rate).toFixed(2);
      rmTotal += est;
      return `<div class="b-card">
        <div class="b-card-top"><span>${m.name}</span><span style="color:red;cursor:pointer" onclick="Manufacturing.prodMats.splice(${i},1);Manufacturing.renderProdEditor()">&#128465;</span></div>
        <div class="grid2" style="margin-top:5px">
          <div><small class="muted">Qty (${m.unit})</small><input class="inp" type="number" step="any" value="${m.qty}" style="margin:0;padding:5px" oninput="Manufacturing.prodMats[${i}].qty=Number(this.value)||0;Manufacturing.updateBannerOnly()"></div>
          <div><small class="muted">Rate (&#8377;)</small><input class="inp" type="number" step="any" value="${m.rate}" style="margin:0;padding:5px" oninput="Manufacturing.prodMats[${i}].rate=Number(this.value)||0;Manufacturing.updateBannerOnly()"></div>
        </div>
      </div>`;
    }).join('') || '<p class="row-sub">Koi raw material select nahi hai</p>';

    $('prodExtraWrap').innerHTML = this.prodExtraCosts.map((e, i) => `
      <div class="b-card" style="display:flex;justify-content:space-between;align-items:center">
        <span><b>${e.name}</b></span>
        <div style="display:flex;align-items:center;gap:6px">
          <input class="inp" type="number" step="any" value="${e.amt}" style="margin:0;width:95px;padding:5px;text-align:right" oninput="Manufacturing.prodExtraCosts[${i}].amt=Number(this.value)||0;Manufacturing.updateBannerOnly()">
          <span style="color:red;cursor:pointer" onclick="Manufacturing.prodExtraCosts.splice(${i},1);Manufacturing.renderProdEditor()">&#128465;</span>
        </div>
      </div>`).join('') || '<p class="row-sub">No additional charges</p>';

    this.updateBannerOnly();
  },

  updateBannerOnly() {
    const qty = Number($('prodQty').value) || 1;
    const rmTotal = +this.prodMats.reduce((s, m) => s + (m.qty * m.rate), 0).toFixed(2);
    const exTotal = +this.prodExtraCosts.reduce((s, e) => s + e.amt, 0).toFixed(2);
    const grand = +(rmTotal + exTotal).toFixed(2);
    const perUnit = +(grand / qty).toFixed(2);
    const shortList = this.prodMats.filter(m => {
      const rm = DB.firmItems().find(x => x.id === m.itemId);
      return rm && (rm.stock - m.qty) < 0;
    }).map(m => {
      const rm = DB.firmItems().find(x => x.id === m.itemId);
      return `${m.name} (${+(rm.stock - m.qty).toFixed(2)} ${m.unit})`;
    });
    const shortWarn = shortList.length ? `<div class="red" style="font-size:11px;margin-top:4px">Note: Short raw material negative me jayega (next purchase me adjust hoga): <b>${shortList.join(', ')}</b></div>` : '';
    $('prodCostBanner').innerHTML = `Raw Materials <b>&#8377;${rmTotal}</b> + Additional Cost <b>&#8377;${exTotal}</b> = <b>&#8377;${grand}</b><br><span class="green">Per Unit Mfg Cost: <b>&#8377;${perUnit}</b></span>${shortWarn}`;
  },

  revertProductionStock(prod) {
    if (prod && prod.id) {
      DB.state.txns = DB.state.txns.filter(t => t.linkedProdId !== prod.id);
    }
    const fg = DB.firmItems().find(x => x.id === prod.fgId);
    if (fg) {
      fg.stock = +(fg.stock - prod.producedQty).toFixed(4);
      if (prod.variantName && Array.isArray(fg.variants)) {
        const vObj = fg.variants.find(v => v.name === prod.variantName);
        if (vObj) vObj.stock = +(vObj.stock - prod.producedQty).toFixed(4);
      }
    }
    (prod.consumed || []).forEach(c => {
      const rm = DB.firmItems().find(x => x.id === c.itemId);
      if (rm) {
        rm.stock = +(rm.stock + c.qty).toFixed(4);
        if (c.variantName && Array.isArray(rm.variants)) {
          const vObj = rm.variants.find(v => v.name === c.variantName);
          if (vObj) vObj.stock = +(vObj.stock + c.qty).toFixed(4);
        }
      }
    });
  },

  deleteProduction(id) {
    const idx = DB.state.productions.findIndex(x => x.id === id);
    if (idx < 0) return;
    if (!confirm('Kya aap is manufacturing entry ko delete karke sabhi items ka stock reverse karna chahte hain?')) return;
    this.revertProductionStock(DB.state.productions[idx]);
    DB.state.productions.splice(idx, 1);
    UI.closeAll();
    DB.save();
  },

  executeProduction() {
    const fgId = Number($('prodFgSel').value);
    if (!fgId) return alert('Pehle Finished Product select karein');
    const variantName = ($('prodVarSel') && $('prodVarSel').value) ? $('prodVarSel').value : '';
    const producedQty = Number($('prodQty').value) || 0;
    if (producedQty <= 0) return alert('Valid Manufacturing Quantity daalein');
    const fg = DB.firmItems().find(x => Number(x.id) === fgId);
    if (!fg) return alert('Selected item nahi mila');

    const editId = $('prodEditId').value;
    if (editId) {
      const oldIdx = DB.state.productions.findIndex(x => x.id === Number(editId));
      if (oldIdx >= 0) {
        this.revertProductionStock(DB.state.productions[oldIdx]);
        DB.state.productions.splice(oldIdx, 1);
      }
    }

    let rmCost = 0;
    const consumed = this.prodMats.map(m => {
      const c = +(m.qty * m.rate).toFixed(2);
      rmCost += c;
      const rm = DB.firmItems().find(x => x.id === m.itemId);
      if (rm) rm.stock = +(rm.stock - m.qty).toFixed(4);
      return { itemId: m.itemId, name: m.name, unit: m.unit, qty: m.qty, rate: m.rate, cost: c };
    });

    const exCost = +this.prodExtraCosts.reduce((s, e) => s + e.amt, 0).toFixed(2);
    const totalCost = +(rmCost + exCost).toFixed(2);
    const unitCost = +(totalCost / producedQty).toFixed(2);

    if (variantName && Array.isArray(fg.variants)) {
      const vObj = fg.variants.find(v => (v.name || '').trim().toLowerCase() === variantName.trim().toLowerCase());
      if (vObj) vObj.stock = +(vObj.stock + producedQty).toFixed(4);
    }
    fg.stock = +(fg.stock + producedQty).toFixed(4);
    fg.purchRate = unitCost;

    DB.state.productions.push({
      id: editId ? Number(editId) : Date.now(),
      firmId: DB.state.activeFirmId,
      fgId: fg.id,
      fgName: fg.name,
      fgUnit: fg.unit,
      producedQty,
      totalCost,
      unitCost,
      consumed,
      extraList: this.prodExtraCosts,
      date: $('prodDate').value || DB.today()
    });
    UI.closeAll();
    DB.save();
    alert(`Manufactured ${producedQty} ${fg.unit} of ${fg.name}! Sabhi items ka stock & Mfg Cost update ho gaya.`);
  }
};
