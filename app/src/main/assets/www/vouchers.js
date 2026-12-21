const Vouchers = {
  curType: 'Sale',
  curPayType: 'Payment-In',
  lines: [],
  curViewTxnId: null,
  overrideTheme: null,
  overrideCopy: null,

  openForm(type, prePartyId = null, editTxn = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    this.curType = type;
    this.lines = editTxn ? JSON.parse(JSON.stringify(editTxn.items)) : [];
    UI.openModal('invModal');

    const titles = {
      Sale: 'Sale', Purchase: 'Purchase',
      SaleOrder: 'Sale Order', PurchaseOrder: 'Purchase Order (PO)',
      Estimate: 'Estimate / Quotation', Proforma: 'Proforma Invoice',
      Challan: 'Delivery Challan', ChallanReturn: 'Goods Return on Challan',
      SaleReturn: 'Sale Return (Credit Note)', PurchaseReturn: 'Purchase Return (Debit Note)'
    };
    $('invFormTitle').textContent = (editTxn ? 'Edit ' : '') + (titles[type] || type);
    $('invEditId').value = editTxn ? editTxn.id : '';
    const count = DB.firmTxns().filter(t => t.type === type).length + 1;
    const fCur = DB.activeFirm();
    const pfx = (type === 'Sale' && fCur && fCur.invPrefix) ? fCur.invPrefix : '';
    const stNo = (type === 'Sale' && fCur && fCur.invStart) ? Number(fCur.invStart) : 1;
    const nextNum = stNo + DB.firmTxns().filter(t => t.type === type).length;
    $('invNo').value = editTxn ? editTxn.no : (pfx ? `${pfx}${String(nextNum).padStart(3, '0')}` : nextNum);
    $('invDate').value = editTxn ? editTxn.date : DB.today();

    $('invTaxMode').value = editTxn ? (editTxn.taxMode || 'incl') : 'incl';
    $('invEway').value = editTxn ? (editTxn.eway || '') : '';
    $('invTrans').value = editTxn ? (editTxn.transport || '') : '';
    $('invVeh').value = editTxn ? (editTxn.veh || '') : '';
    $('invNag').value = editTxn ? (editTxn.nag || '') : '';
    $('invCustPo').value = editTxn ? (editTxn.custPo || '') : '';
    $('invDueDate').value = editTxn ? (editTxn.dueDate || '') : '';
    $('invDeliv').value = editTxn ? (editTxn.deliv || '') : '';
    $('invExtraLabel').value = editTxn && editTxn.extraLabel ? editTxn.extraLabel : 'Shipping / Packing';
    $('invExtraCharge').value = editTxn && editTxn.extra ? editTxn.extra : '';
    $('invDisc').value = editTxn && editTxn.disc ? editTxn.disc : '';
    $('invRoundOff').value = editTxn && editTxn.roundStep !== undefined ? editTxn.roundStep : '1';
    $('invTcsTdsType').value = editTxn && editTxn.tcsTdsType ? editTxn.tcsTdsType : 'none';
    $('invTcsTdsPct').value = editTxn && editTxn.tcsTdsPct ? editTxn.tcsTdsPct : '';
    $('invRedeemPts').value = editTxn && editTxn.redeemPts ? editTxn.redeemPts : '';
    $('invNote').value = editTxn && editTxn.note ? editTxn.note : '';

    $('invRecvLabel').textContent = ['Purchase','SaleReturn'].includes(type) ? 'Paid' : 'Received';
    const defCash = !editTxn && DB.state.prefs && DB.state.prefs.cashSaleDefault && type === 'Sale';
    $('invRecvChk').checked = editTxn ? (editTxn.paidAmt > 0) : defCash;
    $('invRecvAmt').value = editTxn ? (editTxn.paidAmt || '') : '';
    $('invPayMode').value = editTxn ? (editTxn.payMode || 'Cash') : 'Cash';

    const banks = DB.firmBanks();
    $('invBankSel').innerHTML = banks.map(b => `<option value="${b.id}" ${editTxn && editTxn.bankId===b.id?'selected':''}>${b.name}</option>`).join('') || '<option value="">Default Bank</option>';
    this.onInvPayModeChange();

    const parties = DB.firmParties();
    const selPid = editTxn ? editTxn.partyId : prePartyId;
    $('invParty').innerHTML = parties.map(p => `<option value="${p.id}" ${selPid === p.id ? 'selected' : ''}>${p.name}</option>`).join('') || '<option value="">-- Add Party First --</option>';

    $('invDelBtn').textContent = editTxn ? 'Delete Bill' : 'Cancel';
    this.onPartyChange();
    this.renderLines(editTxn ? true : false);
  },

  onInvPayModeChange() {
    $('invBankSel').style.display = $('invPayMode').value === 'Bank / UPI' ? 'block' : 'none';
  },

  onPartyChange() {
    const pid = Number($('invParty').value);
    const p = DB.firmParties().find(x => x.id === pid);
    if (p) {
      if (!$('invEditId').value) $('invDeliv').value = p.shipAddr || p.addr || '';
      $('partyPtsInfo').textContent = 'Available Pts: ' + (p.loyalty || 0);
      $('invPartyBalTag').innerHTML = `Party Balance: &#8377;${DB.fmtNum(Math.abs(p.bal))} ${p.bal>=0?"(Get)":"(Give)"}`;
      $('invPartyBalTag').className = p.bal >= 0 ? 'green' : 'orange';
    }
  },

  // POPUP FOR ADDING / EDITING LINE ITEM WITH BIDIRECTIONAL RATE <-> AMOUNT & DESCRIPTION
  openAddItemPopup(editIdx = -1) {
    const items = DB.firmItems();
    if (!items.length) return alert('Pehle Items tab me jakar kam se kam 1 item add karein');
    $('lineEditIdx').value = editIdx;
    $('lineModalTitle').textContent = editIdx >= 0 ? 'Edit Item in Bill' : 'Add Items to ' + this.curType;
    $('liItemSel').innerHTML = items.map(i => `<option value="${i.id}">${i.name} (${Number(i.stock.toFixed(2))} ${i.unit})</option>`).join('');
    $('lineItemModal').classList.add('open');

    if (editIdx >= 0) {
      const l = this.lines[editIdx];
      $('liItemSel').value = l.id;
      this.renderLineVariantGrid(l.id, l.variantBreakdown || []);
      this.populateLineUnits(l.id, l.isSec ? 'sec' : 'pri');
      $('liQty').value = l.qty;
      $('liRate').value = l.rate;
      $('liAmount').value = l.total;
      $('liDiscPct').value = l.discPct || '';
      $('liFreeQty').value = l.freeQty || '';
      $('liDesc').value = l.desc || '';
      $('liBatch').value = l.batch || '';
      $('liExp').value = l.exp || '';
    } else {
      this.onLineItemSelect();
    }
  },

  closeLinePopup() {
    $('lineItemModal').classList.remove('open');
  },

  populateLineUnits(iid, selMode = 'pri') {
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it) return;
    let uOpts = `<option value="pri" ${selMode==='pri'?'selected':''}>${it.unit}</option>`;
    if (it.secUnit && it.conv > 0) {
      uOpts += `<option value="sec" ${selMode==='sec'?'selected':''}>${it.secUnit} (1 ${it.unit}=${it.conv})</option>`;
    }
    $('liUnit').innerHTML = uOpts;
  },

  onLineItemSelect() {
    const iid = Number($('liItemSel').value);
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it) return;
    this.populateLineUnits(iid, 'pri');
    this.renderLineVariantGrid(iid, []);
    $('liDesc').value = it.desc || '';
    $('liBatch').value = it.batch || '';
    $('liExp').value = it.exp || '';
    $('liQty').value = 1;
    $('liDiscPct').value = '';
    $('liFreeQty').value = '';
    this.onLineUnitChange();
  },

  renderLineVariantGrid(iid, existingBreakdown = []) {
    const it = DB.firmItems().find(x => x.id === iid);
    const box = $('liVariantBox');
    const grid = $('liVariantGrid');
    if (!box || !grid) return;
    if (!it || !Array.isArray(it.variants) || !it.variants.length) {
      box.style.display = 'none';
      grid.innerHTML = '';
      $('liQty').readOnly = false;
      $('liQty').style.background = '#fff';
      return;
    }
    const map = {};
    existingBreakdown.forEach(b => { map[b.name] = b.qty; });
    box.style.display = 'block';
    $('liQty').readOnly = true;
    $('liQty').style.background = '#f1f5f9';
    grid.innerHTML = it.variants.map((v, i) => `
      <div style="display:flex;align-items:center;justify-content:space-between;background:#fff;border:1px solid #cbd5e1;border-radius:8px;padding:5px 7px">
        <div>
          <b style="font-size:12.5px">Size ${v.name}</b>
          <div class="muted" style="font-size:10px">Stk: ${Number(v.stock.toFixed(1))}</div>
        </div>
        <input class="inp li-var-qty" id="liVarQty_${i}" data-vname="${v.name}" type="number" min="0" step="any" placeholder="0" value="${map[v.name] || ''}" oninput="Vouchers.onVariantGridInput()" style="width:62px;margin:0;text-align:center;font-weight:700;padding:5px">
      </div>`).join('');
    this.onVariantGridInput();
  },

  onVariantGridInput() {
    const parts = [];
    let totQty = 0;
    document.querySelectorAll('.li-var-qty').forEach(inp => {
      const q = Number(inp.value) || 0;
      if (q > 0) {
        parts.push(`${inp.dataset.vname}×${q}`);
        totQty += q;
      }
    });
    $('liQty').value = totQty > 0 ? +totQty.toFixed(4) : 0;
    $('liDesc').value = parts.length ? ('Sizes: ' + parts.join(', ')) : '';
    this.onLineQtyOrRateChange();
  },

  collectVariantBreakdown() {
    const list = [];
    document.querySelectorAll('.li-var-qty').forEach(inp => {
      const q = Number(inp.value) || 0;
      if (q > 0) list.push({ name: inp.dataset.vname, qty: q });
    });
    return list;
  },

  onLineUnitChange() {
    const iid = Number($('liItemSel').value);
    const pid = Number($('invParty').value);
    const it = DB.firmItems().find(x => x.id === iid);
    const p = DB.firmParties().find(x => x.id === pid);
    if (!it) return;
    const isSec = $('liUnit').value === 'sec' && it.secUnit && it.conv > 0;
    const isPurch = ['Purchase','PurchaseReturn','PurchaseOrder'].includes(this.curType);
    const specialRate = DB.state.partyRates[`${pid}_${iid}`];

    let basePriRate = it.saleRate;
    if (isPurch) basePriRate = it.purchRate || it.saleRate;
    else if (specialRate) basePriRate = specialRate;
    else if (p && p.group === 'Wholesale' && it.wholeRate > 0) basePriRate = it.wholeRate;

    if ($('invTaxMode').value === 'mrp' && it.mrp > 0) basePriRate = it.mrp;
    $('liRate').value = isSec ? +(basePriRate / it.conv).toFixed(2) : basePriRate;
    this.onLineQtyOrRateChange();
  },

  // WHEN QTY, RATE OR DISCOUNT CHANGES -> AUTO CALCULATE AMOUNT
  onLineQtyOrRateChange() {
    const iid = Number($('liItemSel').value);
    const it = DB.firmItems().find(x => x.id === iid);
    const qty = Number($('liQty').value) || 0;
    const rate = Number($('liRate').value) || 0;
    const discPct = Number($('liDiscPct').value) || 0;
    const mode = $('invTaxMode').value;
    const gst = (DB.state.prefs && DB.state.prefs.compositeScheme && this.curType === 'Sale') ? 0 : (it ? it.gst : 0);

    const netBase = qty * rate * (1 - discPct / 100);
    const amt = (mode === 'excl') ? +(netBase * (1 + gst / 100)).toFixed(2) : +netBase.toFixed(2);
    $('liAmount').value = amt;
  },

  // WHEN USER EDITS TOTAL AMOUNT DIRECTLY -> AUTO ADJUST RATE!
  onLineAmountChange() {
    const iid = Number($('liItemSel').value);
    const it = DB.firmItems().find(x => x.id === iid);
    const qty = Number($('liQty').value) || 1;
    const amt = Number($('liAmount').value) || 0;
    const discPct = Number($('liDiscPct').value) || 0;
    const mode = $('invTaxMode').value;
    const gst = (DB.state.prefs && DB.state.prefs.compositeScheme && this.curType === 'Sale') ? 0 : (it ? it.gst : 0);

    const netBase = (mode === 'excl') ? (amt / (1 + gst / 100)) : amt;
    const factor = qty * (1 - discPct / 100);
    if (factor > 0) {
      $('liRate').value = +(netBase / factor).toFixed(4);
    }
  },

  commitLineItem(addAnother) {
    const iid = Number($('liItemSel').value);
    const pid = Number($('invParty').value);
    const it = DB.firmItems().find(x => x.id === iid);
    if (!it) return;

    const isSec = $('liUnit').value === 'sec' && it.secUnit && it.conv > 0;
    const unitName = isSec ? it.secUnit : it.unit;
    const convFactor = isSec ? (1 / it.conv) : 1;
    const qty = Number($('liQty').value) || 0;
    const freeQty = Number($('liFreeQty').value) || 0;
    const rate = Number($('liRate').value) || 0;
    const discPct = Number($('liDiscPct').value) || 0;
    const gst = (DB.state.prefs && DB.state.prefs.compositeScheme && this.curType === 'Sale') ? 0 : it.gst;

    if (qty <= 0) return alert('Valid Quantity daalein');
    if (pid && this.curType === 'Sale' && !isSec) {
      DB.state.partyRates[`${pid}_${iid}`] = rate;
      if (DB.state.prefs && DB.state.prefs.autoUpdateSalePrice) it.saleRate = rate;
    }

    const variantBreakdown = this.collectVariantBreakdown();
    if (Array.isArray(it.variants) && it.variants.length && !variantBreakdown.length) {
      return alert('Kam se kam 1 size ki quantity daalein');
    }
    const lineObj = {
      id: it.id, name: it.name, desc: $('liDesc').value.trim(), hsn: it.hsn || '', variantBreakdown,
      batch: $('liBatch').value.trim(), exp: $('liExp').value.trim(), serial: it.serial || '',
      unit: unitName, isSec, convFactor, gst, qty, freeQty, rate, discPct,
      costPrice: (it.purchRate || 0) * convFactor
    };

    const editIdx = Number($('lineEditIdx').value);
    if (editIdx >= 0) this.lines[editIdx] = lineObj;
    else this.lines.push(lineObj);

    this.renderLines();
    if (addAnother) {
      $('lineEditIdx').value = '-1';
      this.renderLineVariantGrid(iid, []);
      $('liQty').value = 1;
      $('liFreeQty').value = '';
      $('liDiscPct').value = '';
      $('liDesc').value = '';
      this.onLineQtyOrRateChange();
    } else {
      this.closeLinePopup();
    }
  },

  recalcAllLines() {
    this.renderLines();
  },

  onRecvCheck() {
    if ($('invRecvChk').checked && (!Number($('invRecvAmt').value))) {
      $('invRecvAmt').value = $('invGrand').textContent.replace(/,/g, '');
    } else if (!$('invRecvChk').checked) {
      $('invRecvAmt').value = '';
    }
    this.recalcTotalsOnly();
  },

  calcTotals() {
    const mode = $('invTaxMode').value;
    let subTotal = 0, taxableSum = 0, taxSum = 0, costSum = 0, lineDiscSum = 0, qtySum = 0;
    const computedLines = this.lines.map(l => {
      const gross = l.qty * l.rate;
      const lineDiscAmt = +(gross * (l.discPct || 0) / 100).toFixed(2);
      const netBase = +(gross - lineDiscAmt).toFixed(2);
      let taxable = 0, tax = 0, total = 0;
      if (mode === 'incl' || mode === 'mrp') {
        total = netBase;
        taxable = +(netBase / (1 + l.gst / 100)).toFixed(2);
        tax = +(total - taxable).toFixed(2);
      } else {
        taxable = netBase;
        tax = +(netBase * l.gst / 100).toFixed(2);
        total = +(taxable + tax).toFixed(2);
      }
      subTotal += total;
      taxableSum += taxable;
      taxSum += tax;
      lineDiscSum += lineDiscAmt;
      qtySum += l.qty;
      costSum += (l.qty + (l.freeQty || 0)) * (l.costPrice || 0);
      return { ...l, lineDiscAmt, taxable, tax, total };
    });

    const extra = Number($('invExtraCharge').value) || 0;
    const disc = Number($('invDisc').value) || 0;
    const redeemPts = Number($('invRedeemPts').value) || 0;
    let preTaxRound = subTotal + extra - disc - redeemPts;

    const ttType = $('invTcsTdsType').value;
    const ttPct = Number($('invTcsTdsPct').value) || 0;
    const ttAmt = ttType !== 'none' && ttPct > 0 ? +(preTaxRound * ttPct / 100).toFixed(2) : 0;
    if (ttType === 'TCS') preTaxRound += ttAmt;
    if (ttType === 'TDS') preTaxRound -= ttAmt;

    const roundStep = Number($('invRoundOff').value);
    let grand = Math.max(0, preTaxRound);
    let roundDiff = 0;
    if (roundStep > 0) {
      const rounded = Math.round(grand / roundStep) * roundStep;
      roundDiff = +(rounded - grand).toFixed(2);
      grand = rounded;
    } else {
      grand = +grand.toFixed(2);
    }

    if ($('invRecvChk').checked && !$('invRecvAmt').value && !this._manualRecv) {
      $('invRecvAmt').value = grand;
    }
    const paidAmt = $('invRecvChk').checked ? (Number($('invRecvAmt').value) || 0) : 0;
    const balDue = +(grand - paidAmt).toFixed(2);
    const estProfit = +(taxableSum - costSum - disc).toFixed(2);

    return {
      computedLines, subTotal: +subTotal.toFixed(2), taxableSum: +taxableSum.toFixed(2),
      taxSum: +taxSum.toFixed(2), lineDiscSum: +lineDiscSum.toFixed(2), qtySum,
      extra, disc, redeemPts, ttType, ttPct, ttAmt, roundStep, roundDiff, grand, paidAmt, balDue, estProfit
    };
  },

  renderLines(preserveRecv = false) {
    const calc = this.calcTotals();
    $('billedCount').textContent = calc.computedLines.length;
    $('invLinesBox').innerHTML = calc.computedLines.map((l, idx) => `
      <div class="b-card" onclick="Vouchers.openAddItemPopup(${idx})">
        <div class="b-card-top">
          <span><span class="b-badge">#${idx + 1}</span> ${l.name}</span>
          <span>&#8377; ${DB.fmtNum(l.total)} <b style="color:var(--red);margin-left:8px" onclick="event.stopPropagation();Vouchers.lines.splice(${idx},1);Vouchers.renderLines()">&times;</b></span>
        </div>
        ${l.desc ? `<div style="font-size:11px;color:#374151;margin-top:2px">${l.desc}</div>` : ''}
        <div class="b-card-row">
          <span>Item Subtotal</span>
          <span>${l.qty}${l.freeQty?'+'+l.freeQty+'F':''} ${l.unit} &times; &#8377;${l.rate} = &#8377;${l.taxable}</span>
        </div>
        <div class="b-card-row" style="color:var(--amber)">
          <span>Discount (%): ${l.discPct || 0}</span>
          <span>&#8377; ${l.lineDiscAmt}</span>
        </div>
        <div class="b-card-row">
          <span>Tax GST@${l.gst}%</span>
          <span>&#8377; ${l.tax}</span>
        </div>
      </div>`).join('') || '<div class="empty-box" style="padding:14px">Abhi koi item add nahi hai. Upar <b>+ Add Items</b> dabayein.</div>';

    this.recalcTotalsOnly();
  },

  recalcTotalsOnly() {
    const calc = this.calcTotals();
    $('sumLineDisc').textContent = calc.lineDiscSum;
    $('sumLineQty').textContent = calc.qtySum;
    $('invTaxTot').textContent = DB.fmtNum(calc.taxSum);
    $('invSubTot').textContent = DB.fmtNum(calc.subTotal);
    $('invGrand').textContent = DB.fmtNum(calc.grand);
    $('invBalDue').textContent = DB.fmtNum(calc.balDue);
    if (DB.state.prefs && DB.state.prefs.showLiveProfit && this.curType === 'Sale' && this.lines.length) {
      $('liveProfitTag').textContent = `Est. Profit on Bill: Rs.${calc.estProfit}`;
    } else {
      $('liveProfitTag').textContent = '';
    }
  },

  recalcPurchaseRates(itemIds) {
    const purchTxns = DB.firmTxns().filter(t => t.type === 'Purchase').slice().sort((a, b) => a.date.localeCompare(b.date) || a.id - b.id);
    (itemIds || []).forEach(iid => {
      const it = DB.firmItems().find(x => x.id === iid);
      if (!it) return;
      if (it.variants && it.variants.length) {
        it.variants.forEach(v => {
          let totQ = 0, totV = 0;
          purchTxns.forEach(t => {
            (t.items || []).forEach(l => {
              if (l.id === iid && Array.isArray(l.variantBreakdown)) {
                const vb = l.variantBreakdown.find(b => b.name === v.name);
                if (vb) {
                  const q = vb.qty * (l.convFactor || 1);
                  const r = l.rate / (l.convFactor || 1);
                  totQ += q;
                  totV += q * r;
                }
              }
            });
          });
          if (totQ > 0) v.purchRate = +(totV / totQ).toFixed(2);
        });
        let tvVal = 0, tvQty = 0;
        it.variants.forEach(v => {
          if (v.stock > 0) { tvVal += v.stock * (v.purchRate || 0); tvQty += v.stock; }
        });
        if (tvQty > 0) it.purchRate = +(tvVal / tvQty).toFixed(2);
      } else {
        let totQ = 0, totV = 0;
        purchTxns.forEach(t => {
          (t.items || []).forEach(l => {
            if (l.id === iid) {
              const q = (l.qty + (l.freeQty || 0)) * (l.convFactor || 1);
              const r = l.rate / (l.convFactor || 1);
              totQ += q;
              totV += q * r;
            }
          });
        });
        if (totQ > 0) it.purchRate = +(totV / totQ).toFixed(2);
      }
    });
  },

  applyStockAndBal(txn, multiplier) {
    const stockDir = { Sale: -1, Purchase: 1, SaleReturn: 1, PurchaseReturn: -1, ChallanReturn: 1 }[txn.type] || 0;
    (txn.items || []).forEach(l => {
      const it = DB.firmItems().find(x => x.id === l.id);
      if (it && it.type !== 'Service') {
        const totalUnits = (l.qty + (l.freeQty || 0)) * (l.convFactor || 1);
        it.stock = +(it.stock + (stockDir * totalUnits * multiplier)).toFixed(4);
        if (Array.isArray(l.variantBreakdown) && Array.isArray(it.variants)) {
          l.variantBreakdown.forEach(vb => {
            const vObj = it.variants.find(v => v.name === vb.name);
            if (vObj) {
              vObj.stock = +(vObj.stock + (stockDir * (vb.qty * (l.convFactor || 1)) * multiplier)).toFixed(4);
              // Weighted Average Cost for size/variant when adding Purchase
              if (txn.type === 'Purchase' && multiplier === 1) {
                const addQty = +(vb.qty * (l.convFactor || 1));
                const newRate = +(l.rate / (l.convFactor || 1)).toFixed(2);
                const oldQty = +(vObj.stock - addQty); // stock before this bill
                const oldRate = Number(vObj.purchRate) || 0;
                if (newRate > 0) {
                  if (oldQty > 0 && oldRate > 0) {
                    vObj.purchRate = +(((oldQty * oldRate) + (addQty * newRate)) / (oldQty + addQty)).toFixed(2);
                  } else {
                    vObj.purchRate = newRate;
                  }
                }
              }
            }
          });
          // Sync parent item's weighted average cost from its variants
          if (txn.type === 'Purchase') {
            let tvVal = 0, tvQty = 0;
            it.variants.forEach(v => {
              if (v.stock > 0) { tvVal += v.stock * (v.purchRate || 0); tvQty += v.stock; }
            });
            if (tvQty > 0) it.purchRate = +(tvVal / tvQty).toFixed(2);
          }
        } else if (txn.type === 'Purchase' && multiplier === 1) {
          // Weighted Average Cost for normal item (no variants)
          const addQty = totalUnits;
          const newRate = +(l.rate / (l.convFactor || 1)).toFixed(2);
          const oldQty = +(it.stock - addQty);
          const oldRate = Number(it.purchRate) || 0;
          if (newRate > 0) {
            if (oldQty > 0 && oldRate > 0) {
              it.purchRate = +(((oldQty * oldRate) + (addQty * newRate)) / (oldQty + addQty)).toFixed(2);
            } else {
              it.purchRate = newRate;
            }
          }
        }
      }
    });
    const p = DB.firmParties().find(x => x.id === txn.partyId);
    const unpaid = txn.balDue !== undefined ? txn.balDue : (txn.payStatus === 'credit' ? txn.total : 0);
    if (p && unpaid !== 0) {
      const balDir = { Sale: 1, Purchase: -1, SaleReturn: -1, PurchaseReturn: 1 }[txn.type] || 0;
      p.bal = +(p.bal + (balDir * unpaid * multiplier)).toFixed(2);
    }
    if (p && txn.type === 'Sale') {
      p.loyalty = Math.max(0, (p.loyalty || 0) + ((txn.earnedPts || 0) - (txn.redeemPts || 0)) * multiplier);
    }
  },

  handleBottomDelete() {
    const editId = $('invEditId').value;
    if (editId) this.deleteVoucher(Number(editId));
    else UI.closeAll();
  },

  saveVoucher() {
    if (!this.lines.length) return alert('Kam se kam 1 item add karein');
    const pid = Number($('invParty').value);
    const p = DB.firmParties().find(x => x.id === pid);
    if (!p) return alert('Party select karein');
    const calc = this.calcTotals();
    const editId = $('invEditId').value;

    if (editId) {
      const oldIdx = DB.state.txns.findIndex(x => x.id === Number(editId));
      if (oldIdx >= 0) {
        Manufacturing.revertAutoProductionForSale(Number(editId));
        this.applyStockAndBal(DB.state.txns[oldIdx], -1);
        DB.state.txns.splice(oldIdx, 1);
      }
    }

    const firm = DB.activeFirm();
    const earnedPts = (this.curType === 'Sale' && firm.loyaltyPct > 0) ? Math.floor((calc.grand * firm.loyaltyPct) / 100) : 0;
    const payMode = $('invPayMode').value;
    const payStatus = calc.paidAmt >= calc.grand ? (payMode === 'Bank / UPI' ? 'bank' : 'cash') : (calc.paidAmt > 0 ? 'partial' : 'credit');

    const txn = {
      id: editId ? Number(editId) : Date.now(),
      firmId: DB.state.activeFirmId,
      type: this.curType,
      no: $('invNo').value,
      date: $('invDate').value,
      dueDate: $('invDueDate').value,
      custPo: $('invCustPo').value.trim(),
      partyId: p.id,
      partyName: p.name,
      partyGstin: p.gstin || '',
      partyState: p.state || firm.state,
      taxMode: $('invTaxMode').value,
      payStatus,
      payMode,
      bankId: Number($('invBankSel').value) || null,
      paidAmt: calc.paidAmt,
      balDue: calc.balDue,
      eway: $('invEway').value.trim(),
      transport: $('invTrans').value.trim(),
      veh: $('invVeh').value.trim(),
      nag: $('invNag').value.trim(),
      deliv: $('invDeliv').value.trim(),
      note: $('invNote').value.trim(),
      items: calc.computedLines,
      subTotal: calc.subTotal,
      taxableTotal: calc.taxableSum,
      taxTotal: calc.taxSum,
      extraLabel: $('invExtraLabel').value.trim() || 'Extra Charges',
      extra: calc.extra,
      disc: calc.disc,
      redeemPts: calc.redeemPts,
      earnedPts,
      tcsTdsType: calc.ttType,
      tcsTdsPct: calc.ttPct,
      tcsTdsAmt: calc.ttAmt,
      roundStep: calc.roundStep,
      roundDiff: calc.roundDiff,
      estProfit: calc.estProfit,
      total: calc.grand
    };

    const autoMfgMode = (DB.state.prefs && DB.state.prefs.autoMfgOnSale) || 'off';
    if (txn.type === 'Sale' && autoMfgMode !== 'off') {
      Manufacturing.autoManufactureForSale(txn, autoMfgMode);
    }
    this.applyStockAndBal(txn, 1);
    p.lastDate = txn.date;
    DB.state.txns.push(txn);
    DB.save();
    this.viewInvoice(txn.id);
  },

  deleteVoucher(id) {
    const idx = DB.state.txns.findIndex(x => x.id === id);
    if (idx < 0) return;
    if (!confirm('Kya aap is bill ko delete karke Recycle Bin me bhejna chahte hain?')) return;
    const txn = DB.state.txns[idx];
    Manufacturing.revertAutoProductionForSale(txn.id);
    this.applyStockAndBal(txn, -1);
    DB.state.recycleBin.push({ ...txn, deletedOn: DB.today() });
    DB.state.txns.splice(idx, 1);
    UI.closeAll();
    DB.save();
  },

  openRecycleBin() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const bin = DB.firmBin().slice().reverse();
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Recycle Bin (Deleted Bills)';
    const header = bin.length ? `<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px">
      <span class="muted" style="font-size:12px">Total: ${bin.length} deleted bill(s)</span>
      <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Vouchers.emptyRecycleBin()">Empty Bin (Delete All)</button>
    </div>` : '';
    $('utilBody').innerHTML = header + (bin.map(t => `
      <div class="row-item">
        <div><b>${t.type} #${t.no} - ${t.partyName}</b><div class="row-sub">Deleted: ${DB.fmtDate(t.deletedOn)} &bull; &#8377;${DB.fmtNum(t.total)}</div></div>
        <div style="display:flex;gap:5px;flex-shrink:0">
          <button class="btn-pill-blue" onclick="Vouchers.restoreFromBin(${t.id})">Restore</button>
          <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Vouchers.permanentDeleteFromBin(${t.id})">Delete</button>
        </div>
      </div>`).join('') || '<p class="muted">Recycle Bin khali hai.</p>');
  },

  permanentDeleteFromBin(id) {
    if (!confirm('Is bill ko PERMANENTLY delete karein? Yeh wapas restore nahi ho sakega.')) return;
    DB.state.recycleBin = (DB.state.recycleBin || []).filter(x => x.id !== id);
    DB.save();
    this.openRecycleBin();
  },

  emptyRecycleBin() {
    if (!confirm('Is firm ke saare deleted bills PERMANENTLY delete karein?')) return;
    DB.state.recycleBin = (DB.state.recycleBin || []).filter(x => x.firmId !== DB.state.activeFirmId);
    DB.save();
    this.openRecycleBin();
  },

  restoreFromBin(id) {
    const idx = DB.state.recycleBin.findIndex(x => x.id === id);
    if (idx < 0) return;
    const txn = DB.state.recycleBin[idx];
    delete txn.deletedOn;
    this.applyStockAndBal(txn, 1);
    DB.state.txns.push(txn);
    DB.state.recycleBin.splice(idx, 1);
    DB.save();
    this.openRecycleBin();
  },

  convertToFinal(id, targetType) {
    const src = DB.firmTxns().find(t => t.id === id);
    if (!src) return;
    src.status = 'converted';
    const newTxn = {
      ...JSON.parse(JSON.stringify(src)),
      id: Date.now(),
      type: targetType,
      no: DB.firmTxns().filter(t => t.type === targetType).length + 1,
      date: DB.today(),
      status: 'active'
    };
    this.applyStockAndBal(newTxn, 1);
    DB.state.txns.push(newTxn);
    DB.save();
    this.viewInvoice(newTxn.id);
  },

  // EDIT OR DELETE ANY NON-INVOICE TRANSACTION (PAYMENT-IN/OUT, EXPENSE, BANK CONTRA)
  editAnyTxn(id) {
    const t = DB.firmTxns().find(x => x.id === id);
    if (!t) return;
    if (['CashToBank','BankToCash','BankToBank','BankAdj'].includes(t.type)) {
      return Reports.openBankTxnEditor(t);
    }
    this.openPayForm(t.type, t);
  },

  openPayForm(type, editTxn = null) {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    this.curPayType = type;
    UI.openModal('payModal');
    $('payTitle').textContent = (editTxn ? 'Edit ' : '') + (type === 'OtherIncome' ? 'Other Income' : type);
    $('payEditId').value = editTxn ? editTxn.id : '';
    $('payDate').value = editTxn ? editTxn.date : DB.today();
    $('payAmt').value = editTxn ? editTxn.total : '';
    $('payDisc').value = editTxn && editTxn.payDisc ? editTxn.payDisc : '';
    $('payMode').value = editTxn ? (editTxn.mode || 'Cash') : 'Cash';
    $('payRef').value = editTxn ? (editTxn.ref || '') : '';
    $('payNote').value = editTxn ? (editTxn.note || '') : '';
    $('expItemName').value = editTxn ? (editTxn.itemName || '') : '';

    const noParty = (type === 'Expense' || type === 'OtherIncome');
    $('payParty').style.display = noParty ? 'none' : 'block';
    $('payDiscRow').style.display = noParty ? 'none' : 'grid';
    $('expCat').style.display = type === 'Expense' ? 'block' : 'none';
    $('expItemName').style.display = type === 'Expense' ? 'block' : 'none';
    if (editTxn && editTxn.cat) $('expCat').value = editTxn.cat;

    if (!noParty) {
      $('payParty').innerHTML = DB.firmParties().map(p => `<option value="${p.id}" ${editTxn && editTxn.partyId===p.id?'selected':''}>${p.name} (Bal: &#8377;${DB.fmtNum(Math.abs(p.bal))})</option>`).join('');
    }
    const banks = DB.firmBanks();
    $('payBankSel').innerHTML = banks.map(b => `<option value="${b.id}" ${editTxn && editTxn.bankId===b.id?'selected':''}>${b.name}</option>`).join('') || '<option value="">Default Bank</option>';
    $('payDeleteBtn').style.display = editTxn ? 'block' : 'none';
  },

  onPayModeChange() {},

  revertPayTxn(t) {
    if (t.partyId && (t.type === 'Payment-In' || t.type === 'Payment-Out')) {
      const p = DB.firmParties().find(x => x.id === t.partyId);
      const settle = (t.total || 0) + (t.payDisc || 0);
      if (p) p.bal = +(p.bal - (t.type === 'Payment-In' ? -settle : settle)).toFixed(2);
    }
  },

  deleteCurrentPay() {
    const id = Number($('payEditId').value);
    const idx = DB.state.txns.findIndex(x => x.id === id);
    if (idx < 0) return;
    if (!confirm('Kya aap is transaction entry ko permanently delete karna chahte hain?')) return;
    this.revertPayTxn(DB.state.txns[idx]);
    DB.state.txns.splice(idx, 1);
    UI.closeAll();
    DB.save();
  },

  savePayOrExp() {
    const amt = Number($('payAmt').value) || 0;
    const disc = Number($('payDisc').value) || 0;
    if (amt <= 0 && disc <= 0) return alert('Valid amount daalein');
    const editId = $('payEditId').value;
    if (editId) {
      const oldIdx = DB.state.txns.findIndex(x => x.id === Number(editId));
      if (oldIdx >= 0) {
        this.revertPayTxn(DB.state.txns[oldIdx]);
        DB.state.txns.splice(oldIdx, 1);
      }
    }

    const date = $('payDate').value || DB.today();
    const mode = $('payMode').value;
    const ref = $('payRef').value.trim();
    const note = $('payNote').value.trim();
    const bankId = Number($('payBankSel').value) || null;

    if (this.curPayType === 'Expense' || this.curPayType === 'OtherIncome') {
      const cat = this.curPayType === 'Expense' ? $('expCat').value : (note || 'Other Income');
      const itemName = $('expItemName').value.trim();
      DB.state.txns.push({
        id: editId ? Number(editId) : Date.now(), firmId: DB.state.activeFirmId, type: this.curPayType,
        cat, itemName, partyName: itemName ? `${cat} (${itemName})` : cat,
        total: amt, date, mode, bankId, ref, note
      });
    } else {
      const pid = Number($('payParty').value);
      const p = DB.firmParties().find(x => x.id === pid);
      if (!p) return alert('Party select karein');
      const settleTotal = amt + disc;
      p.bal = +(p.bal + (this.curPayType === 'Payment-In' ? -settleTotal : settleTotal)).toFixed(2);
      p.lastDate = date;
      DB.state.txns.push({
        id: editId ? Number(editId) : Date.now(), firmId: DB.state.activeFirmId, type: this.curPayType,
        partyId: p.id, partyName: p.name, total: amt, payDisc: disc, date, mode, bankId, ref, note
      });
      if (mode === 'Cheque' && !editId) {
        DB.state.cheques.push({
          id: Date.now() + 1, firmId: DB.state.activeFirmId,
          dir: this.curPayType === 'Payment-In' ? 'Received' : 'Issued',
          partyName: p.name, no: ref || 'CHQ', amount: amt, date, status: 'Open'
        });
      }
    }
    UI.closeAll();
    DB.save();
  },

  changePreviewTheme(val) {
    this.overrideTheme = val;
    this.viewInvoice(this.curViewTxnId);
  },

  changeCopyTag(val) {
    this.overrideCopy = val;
    this.viewInvoice(this.curViewTxnId);
  },

  // AUTO-SCALING A4 INVOICE PRINT TEMPLATE (FITS FULL PAGE WITHOUT EMPTY SPACE OR PAGE OVERFLOW)
  viewInvoice(id) {
    const t = DB.firmTxns().find(x => x.id === id);
    if (!t) return;
    this.curViewTxnId = id;
    const p = DB.firmParties().find(x => x.id === t.partyId) || {};
    const f = DB.activeFirm();
    const tpl = Object.assign({}, DEFAULT_TPL, f.tpl || {});
    const theme = this.overrideTheme || tpl.theme || 'classic';
    const copyTag = this.overrideCopy || tpl.copyTag || 'ORIGINAL';

    UI.openModal('previewModal');
    $('prevModalTitle').textContent = 'A4 Invoice Preview';
    $('prevThemeSel').style.display = 'inline-block';
    $('prevCopySel').style.display = 'inline-block';
    $('prevThemeSel').value = theme;
    $('prevCopySel').value = copyTag;

    const titleMap = {
      Sale: 'Tax Invoice', Purchase: 'Purchase Bill',
      SaleOrder: 'Sale Order', PurchaseOrder: 'Purchase Order',
      Estimate: 'Estimate / Quotation', Proforma: 'Proforma Invoice',
      Challan: 'Delivery Challan', ChallanReturn: 'Challan Return',
      SaleReturn: 'Credit Note', PurchaseReturn: 'Debit Note'
    };
    const docTitle = titleMap[t.type] || t.type;

    let actBtns = `<button class="btn-pill-blue" onclick="Vouchers.openForm('${t.type}',${t.partyId},DB.firmTxns().find(x=>x.id===${t.id}))">Edit Bill</button>
                   <button class="btn-pill-blue" style="background:#fee2e2;color:var(--red)" onclick="Vouchers.deleteVoucher(${t.id})">Delete</button>`;
    if (['Estimate','Proforma','Challan','SaleOrder'].includes(t.type) && t.status !== 'converted') {
      actBtns += `<button class="btn-pill-blue" style="background:var(--green);color:#fff" onclick="Vouchers.convertToFinal(${t.id},'Sale')">Convert to Sale</button>`;
    }
    if (t.type === 'PurchaseOrder' && t.status !== 'converted') {
      actBtns += `<button class="btn-pill-blue" style="background:var(--green);color:#fff" onclick="Vouchers.convertToFinal(${t.id},'Purchase')">Convert to Purchase</button>`;
    }
    $('prevActionRow').innerHTML = actBtns;

    const hideChallanAmt = (t.type === 'Challan' && !tpl.printChallanAmt);

    if (theme === 'thermal80' || theme === 'thermal58') {
      const itemsHtml = t.items.map(l => `<div>${l.name}${l.desc?' ('+l.desc+')':''}<br>${l.qty}${l.freeQty?'+'+l.freeQty+'F':''} ${l.unit} ${hideChallanAmt ? '' : 'x ' + l.rate + ' = <b>' + l.total + '</b>'}</div>`).join('<hr style="border:none;border-top:1px dashed #666;margin:3px 0">');
      $('printArea').innerHTML = `<div class="thermal-paper ${theme === 'thermal58' ? 't58' : ''}">
        <div style="text-align:center"><b>${f.name}</b><br>${f.addr || ''}<br>Ph: ${f.phone || ''}<br>${f.gstin ? 'GSTIN: ' + f.gstin : ''}</div>
        <hr style="border:none;border-top:1px dashed #000;margin:5px 0">
        <div><b>${docTitle} #${t.no}</b> (${copyTag})<br>Date: ${DB.fmtDate(t.date)} | Party: ${p.name || t.partyName}</div>
        <hr style="border:none;border-top:1px dashed #000;margin:5px 0">
        ${itemsHtml}
        ${hideChallanAmt ? '' : `<hr style="border:none;border-top:1px dashed #000;margin:5px 0">
        <div>${tpl.showGst ? `Taxable: Rs.${t.taxableTotal}<br>GST: Rs.${t.taxTotal}<br>` : ''}<b>GRAND TOTAL: Rs.${t.total}</b></div>`}
        <div style="text-align:center;margin-top:8px">Thank You!</div>
      </div>`;
      return;
    }

    if (theme === 'tally') {
      const isInterstate = (p.state || f.state) !== f.state;
      const cnt = t.items.length;
      const blankCount = cnt < 6 ? (6 - cnt) : 1;
      const blanks = Array.from({ length: blankCount }).map(() => `<tr style="height:22px"><td>&nbsp;</td><td></td><td></td><td></td><td></td><td></td><td></td></tr>`).join('');

      const tallyRows = t.items.map((l, idx) => `<tr>
        <td style="text-align:center">${idx + 1}</td>
        <td><b>${l.name}</b>${l.desc ? '<br><span style="font-size:10px">' + l.desc.replace(/\n/g, '<br>') + '</span>' : ''}</td>
        <td style="text-align:center">${l.hsn || '-'}</td>
        <td class="num"><b>${l.qty} ${l.unit}</b></td>
        <td class="num">${l.rate}</td>
        <td style="text-align:center">${l.unit}</td>
        <td class="num"><b>${l.taxable.toFixed(2)}</b></td>
      </tr>`).join('');

      const taxLines = isInterstate
        ? `<tr><td></td><td style="text-align:right;font-weight:700">IGST</td><td></td><td></td><td></td><td></td><td class="num"><b>${t.taxTotal.toFixed(2)}</b></td></tr>`
        : `<tr><td></td><td style="text-align:right;font-weight:700">CGST</td><td></td><td></td><td></td><td></td><td class="num"><b>${(t.taxTotal/2).toFixed(2)}</b></td></tr>
           <tr><td></td><td style="text-align:right;font-weight:700">SGST</td><td></td><td></td><td></td><td></td><td class="num"><b>${(t.taxTotal/2).toFixed(2)}</b></td></tr>`;

      const extraLine = t.extra ? `<tr><td></td><td style="text-align:right;font-weight:700">${t.extraLabel || 'Extra Charges'}</td><td></td><td></td><td></td><td></td><td class="num"><b>${t.extra.toFixed(2)}</b></td></tr>` : '';
      const discLine = t.disc ? `<tr><td></td><td style="text-align:right;font-weight:700">Less: Discount</td><td></td><td></td><td></td><td></td><td class="num"><b>-${t.disc.toFixed(2)}</b></td></tr>` : '';
      const roundLine = t.roundDiff ? `<tr><td></td><td style="text-align:right;font-weight:700">Round off</td><td></td><td></td><td></td><td></td><td class="num"><b>${t.roundDiff.toFixed(2)}</b></td></tr>` : '';

      const hsnMap = {};
      t.items.forEach(l => {
        const k = l.hsn || 'NA';
        if (!hsnMap[k]) hsnMap[k] = { hsn: k, taxable: 0, tax: 0, gst: l.gst };
        hsnMap[k].taxable += l.taxable;
        hsnMap[k].tax += l.tax;
      });
      const hsnRows = Object.values(hsnMap).map(h => isInterstate
        ? `<tr><td>${h.hsn}</td><td class="num">${h.taxable.toFixed(2)}</td><td class="num">${h.gst}%</td><td class="num">${h.tax.toFixed(2)}</td><td class="num"><b>${h.tax.toFixed(2)}</b></td></tr>`
        : `<tr><td>${h.hsn}</td><td class="num">${h.taxable.toFixed(2)}</td><td class="num">${(h.gst/2).toFixed(2)}%</td><td class="num">${(h.tax/2).toFixed(2)}</td><td class="num">${(h.gst/2).toFixed(2)}%</td><td class="num">${(h.tax/2).toFixed(2)}</td><td class="num"><b>${h.tax.toFixed(2)}</b></td></tr>`
      ).join('');

      const sigImg = (tpl.showSig && f.sig) ? `<img src="${f.sig}" style="max-height:42px;display:block;margin-left:auto">` : '<br><br>';

      const tCnt = t.items.length;
      const tFont = tCnt <= 8 ? '11px' : (tCnt <= 14 ? '10px' : (tCnt <= 22 ? '9px' : '8.2px'));
      const tPad = tCnt <= 8 ? '3px 5px' : (tCnt <= 14 ? '2px 4px' : (tCnt <= 22 ? '1.5px 4px' : '1px 3px'));
      $('printArea').innerHTML = `<div class="tally-box" style="font-size:${tFont};--tally-td-pad:${tPad}">
        <div style="text-align:center;font-weight:800;font-size:13px;padding:4px 6px;border-bottom:1px solid #000">
          ${docTitle} <span style="float:right;font-size:9.5px;font-weight:600">(${copyTag} FOR RECIPIENT)</span>
        </div>
        <table class="tally-grid">
          <tr>
            <td style="width:50%;padding:0">
              <div style="padding:5px 6px;border-bottom:1px solid #000">
                <b style="font-size:12.5px">${f.name}</b><br>
                ${f.addr || ''}<br>
                ${f.gstin ? 'GSTIN/UIN: <b>' + f.gstin + '</b><br>' : ''}
                State Name : ${f.state}<br>
                ${f.phone ? 'Contact : ' + f.phone + '<br>' : ''}
                ${f.email ? 'E-Mail : ' + f.email : ''}
              </div>
              <div style="padding:5px 6px">
                <span style="font-size:10px">Buyer (Bill to)</span><br>
                <b style="font-size:12px">${p.name || t.partyName}</b><br>
                ${p.addr || ''}<br>
                ${p.shipAddr ? 'Ship To: ' + p.shipAddr + '<br>' : ''}
                ${p.gstin ? 'GSTIN/UIN : <b>' + p.gstin + '</b><br>' : ''}
                State Name : ${p.state || f.state}
              </div>
            </td>
            <td style="width:50%;padding:0">
              <table style="width:100%;border-collapse:collapse;font-size:10px">
                <tr>
                  <td style="width:34%;border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">Invoice No.<br><b>${t.no}</b></td>
                  <td style="width:33%;border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">e-Way Bill No.<br><b>${t.eway || ''}</b></td>
                  <td style="width:33%;border-bottom:1px solid #000;padding:3px 4px">Dated<br><b>${DB.fmtDate(t.date)}</b></td>
                </tr>
                <tr>
                  <td colspan="2" style="border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">Delivery Note<br><b>${t.nag ? 'NAG: ' + t.nag : ''}</b></td>
                  <td style="border-bottom:1px solid #000;padding:3px 4px">Mode/Terms of Payment<br><b>${t.payStatus ? t.payStatus.toUpperCase() : ''}</b></td>
                </tr>
                <tr>
                  <td colspan="2" style="border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">Buyer's Order No.<br><b>${t.custPo || ''}</b></td>
                  <td style="border-bottom:1px solid #000;padding:3px 4px">Dated<br><b>${t.dueDate ? DB.fmtDate(t.dueDate) : ''}</b></td>
                </tr>
                <tr>
                  <td colspan="2" style="border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">Dispatch Doc No.<br><b>${t.dispatchDoc || ''}</b></td>
                  <td style="border-bottom:1px solid #000;padding:3px 4px">Delivery Note Date<br><b>${t.delivDate ? DB.fmtDate(t.delivDate) : ''}</b></td>
                </tr>
                <tr>
                  <td colspan="2" style="border-bottom:1px solid #000;border-right:1px solid #000;padding:3px 4px">Dispatched through<br><b>${t.transport || ''}</b></td>
                  <td style="border-bottom:1px solid #000;padding:3px 4px">Destination<br><b>${t.deliv || ''}</b></td>
                </tr>
                <tr>
                  <td colspan="2" style="border-right:1px solid #000;padding:3px 4px">Bill of Lading/LR-RR No.<br><b>${t.lrNo || ''}</b></td>
                  <td style="padding:3px 4px">Motor Vehicle No.<br><b>${t.veh || ''}</b></td>
                </tr>
              </table>
            </td>
          </tr>
        </table>

        <table class="tally-items">
          <tr>
            <th style="width:32px">Sl No.</th>
            <th>Description of Goods</th>
            <th style="width:65px">HSN/SAC</th>
            <th style="width:82px" class="num">Quantity</th>
            <th style="width:68px" class="num">Rate</th>
            <th style="width:42px">per</th>
            <th style="width:92px" class="num">Amount</th>
          </tr>
          ${tallyRows}
          ${blanks}
          ${taxLines}
          ${extraLine}
          ${discLine}
          ${roundLine}
          <tr class="tally-tot-row" style="display:table-row !important;border-top:1px solid #000;font-weight:700">
            <td></td>
            <td style="text-align:right">Total</td>
            <td></td>
            <td class="num">${t.items.reduce((s, l) => s + l.qty, 0)} ${t.items[0]?.unit || ''}</td>
            <td></td>
            <td></td>
            <td class="num" style="font-size:12px">&#8377; ${t.total.toFixed(2)}</td>
          </tr>
        </table>

        <div style="padding:4px 6px;border-bottom:1px solid #000;display:flex;justify-content:space-between">
          <div>Amount Chargeable (in words)<br><b>Indian Rupees ${Reports.amountInWords(t.total, false)}</b></div>
          <div style="font-size:10px"><i>E. &amp; O.E</i></div>
        </div>

        <table class="tally-grid" style="font-size:10px">
          <tr>
            <th rowspan="2">HSN/SAC</th>
            <th rowspan="2" class="num">Taxable Value</th>
            ${isInterstate
              ? `<th colspan="2" style="text-align:center">Integrated Tax</th>`
              : `<th colspan="2" style="text-align:center">CGST</th><th colspan="2" style="text-align:center">SGST/UTGST</th>`}
            <th rowspan="2" class="num">Total Tax Amount</th>
          </tr>
          <tr>
            ${isInterstate
              ? `<th class="num">Rate</th><th class="num">Amount</th>`
              : `<th class="num">Rate</th><th class="num">Amount</th><th class="num">Rate</th><th class="num">Amount</th>`}
          </tr>
          ${hsnRows}
          <tr style="font-weight:700">
            <td>Total</td>
            <td class="num">${t.taxableTotal.toFixed(2)}</td>
            ${isInterstate
              ? `<td></td><td class="num">${t.taxTotal.toFixed(2)}</td>`
              : `<td></td><td class="num">${(t.taxTotal/2).toFixed(2)}</td><td></td><td class="num">${(t.taxTotal/2).toFixed(2)}</td>`}
            <td class="num">${t.taxTotal.toFixed(2)}</td>
          </tr>
        </table>

        <div style="padding:4px 6px;border-bottom:1px solid #000">
          Tax Amount (in words) : <b>Indian Rupees ${Reports.amountInWords(t.taxTotal, true)}</b>
        </div>

        <table style="width:100%;border-collapse:collapse;font-size:10px">
          <tr>
            <td style="width:55%;padding:5px 6px;border-right:1px solid #000;vertical-align:bottom">
              ${tpl.showBank && f.bank ? `<b>Bank:</b> ${f.bank} | A/C: ${f.ac || '-'} | IFSC: ${f.ifsc || '-'}<br>` : ''}
              <u>Declaration</u><br>
              We declare that this invoice shows the actual price of the goods described and that all particulars are true and correct.
            </td>
            <td style="width:45%;padding:5px 6px;text-align:right;vertical-align:bottom">
              for <b>${f.name}</b>
              ${sigImg}
              Authorised Signatory
            </td>
          </tr>
        </table>
        <div style="text-align:center;font-size:9.5px;padding:3px;border-top:1px solid #000">This is a Computer Generated Invoice</div>
      </div>`;
      return;
    }

    // DYNAMIC A4 AUTO-FIT CALCULATION: Adjusts font-size, cell padding & filler spacer rows based on item count
    const cnt = t.items.length;
    const dynFont = cnt <= 5 ? '12px' : (cnt <= 10 ? '11px' : (cnt <= 16 ? '10px' : '9px'));
    const dynPad = cnt <= 5 ? '7px' : (cnt <= 10 ? '5px' : (cnt <= 16 ? '3.5px' : '2.5px'));
    const targetRows = cnt < 8 ? 8 : cnt;
    const colCount = 5 + (tpl.showHsn?1:0) + (tpl.showFreeCol?1:0) + (tpl.showGst&&!hideChallanAmt?1:0) + (tpl.showDiscCol&&!hideChallanAmt?1:0) + (hideChallanAmt?0:2);
    let fillerRows = '';
    for (let r = cnt; r < targetRows; r++) {
      fillerRows += `<tr style="height:22px">${'<td>&nbsp;</td>'.repeat(colCount)}</tr>`;
    }

    const isInterstate = (p.state || f.state) !== f.state;
    const hsnMap = {};
    t.items.forEach(l => {
      const k = l.hsn || 'NA';
      if (!hsnMap[k]) hsnMap[k] = { hsn: k, taxable: 0, tax: 0, gst: l.gst };
      hsnMap[k].taxable += l.taxable;
      hsnMap[k].tax += l.tax;
    });

    const hsnRows = Object.values(hsnMap).map(h => isInterstate
      ? `<tr><td>${h.hsn}</td><td class="num">&#8377;${h.taxable.toFixed(2)}</td><td class="num">${h.gst}%</td><td class="num">&#8377;${h.tax.toFixed(2)}</td><td class="num">&#8377;${h.tax.toFixed(2)}</td></tr>`
      : `<tr><td>${h.hsn}</td><td class="num">&#8377;${h.taxable.toFixed(2)}</td><td class="num">${(h.gst/2)}%</td><td class="num">&#8377;${(h.tax/2).toFixed(2)}</td><td class="num">${(h.gst/2)}%</td><td class="num">&#8377;${(h.tax/2).toFixed(2)}</td><td class="num">&#8377;${h.tax.toFixed(2)}</td></tr>`
    ).join('');

    const taxHeader = isInterstate
      ? `<tr><th>HSN</th><th>Taxable amount</th><th>IGST Rate</th><th>IGST Amt</th><th>Total Tax Amount</th></tr>`
      : `<tr><th>HSN</th><th>Taxable amount</th><th>CGST Rate</th><th>CGST Amt</th><th>SGST Rate</th><th>SGST Amt</th><th>Total Tax Amount</th></tr>`;

    const itemRows = t.items.map((l, idx) => {
      const batchTxt = (tpl.showBatch && (l.batch || l.exp || l.serial))
        ? `<br><span style="font-size:0.88em;color:#444">${l.batch ? 'Batch:' + l.batch + ' ' : ''}${l.exp ? 'Exp:' + l.exp + ' ' : ''}${l.serial ? 'SN:' + l.serial : ''}</span>` : '';
      return `<tr>
        <td>${idx + 1}</td>
        <td><b>${l.name}</b>${l.desc ? '<br><span style="font-size:0.92em">' + l.desc.replace(/\n/g, '<br>') + '</span>' : ''}${batchTxt}</td>
        ${tpl.showHsn ? `<td>${l.hsn || '-'}</td>` : ''}
        <td class="num">${l.qty}</td>
        ${tpl.showFreeCol ? `<td class="num">${l.freeQty || '-'}</td>` : ''}
        <td>${l.unit}</td>
        ${tpl.showGst && !hideChallanAmt ? `<td class="num">${l.gst}%</td>` : ''}
        ${tpl.showDiscCol && !hideChallanAmt ? `<td class="num">${l.discPct ? l.discPct + '%' : '-'}</td>` : ''}
        ${hideChallanAmt ? '' : `<td class="num">&#8377;${l.rate}</td><td class="num">&#8377;${l.total}</td>`}
      </tr>`;
    }).join('');

    const partyCustomPrint = ((DB.state.prefs && DB.state.prefs.partyFields) || [])
      .filter(cf => cf.enabled && cf.print && p.custom && p.custom[cf.name])
      .map(cf => `${cf.name}: <b>${p.custom[cf.name]}</b>`).join(' | ');

    const logoHtml = (tpl.showLogo && f.logo)
      ? `<img src="${f.logo}" style="width:${tpl.logoSize||52}px;height:${tpl.logoSize||52}px;object-fit:contain;border-radius:6px;margin-right:10px">` : '';
    const sigImg = (tpl.showSig && f.sig) ? `<img src="${f.sig}" style="max-height:48px;display:block;margin-left:auto">` : '<br><br>';
    const qrHtml = (tpl.showQr && f.upi && !hideChallanAmt)
      ? `<div style="text-align:center;margin-left:8px">${DB.makeOfflineQrSvg(`upi://pay?pa=${f.upi}&pn=${encodeURIComponent(f.name)}&am=${t.total}&cu=INR`, 66)}<div style="font-size:8.5px">Scan to Pay</div></div>` : '';

    const modeCls = theme === 'modern' ? 'modern-mode' : (theme === 'a5' ? 'a5-mode' : '');
    const topHeader = theme === 'modern'
      ? `<div class="inv-modern-banner"><div><b>${docTitle.toUpperCase()}</b></div><div style="font-size:10px">${copyTag}</div></div>`
      : `<div style="text-align:center;font-weight:800;font-size:14px;margin-bottom:4px;color:${tpl.accent}">${docTitle} <span style="float:right;font-size:10px;color:#555">${copyTag}</span></div>`;

    $('printArea').innerHTML = `<div class="a4-sheet ${modeCls}" style="--inv-accent:${tpl.accent};--inv-fs:${dynFont};--inv-pad:${dynPad}">
      <div>
        ${topHeader}
        <table class="inv-tbl">
          <tr>
            <td style="width:52%">
              <div style="display:flex;align-items:flex-start">
                ${logoHtml}
                <div>
                  <b style="font-size:1.15em;color:${tpl.accent}">${f.name}</b><br>
                  ${f.addr || ''}<br>
                  ${f.phone ? 'Phone no.: ' + f.phone + '<br>' : ''}
                  ${f.email ? 'Email: ' + f.email + '<br>' : ''}
                  ${f.gstin ? 'GSTIN: <b>' + f.gstin + '</b><br>' : ''}
                  State: ${f.state}
                </div>
              </div>
            </td>
            <td>
              <table style="width:100%;font-size:0.95em">
                <tr><td>Invoice No.<br><b>${t.no}</b></td><td>Date<br><b>${DB.fmtDate(t.date)}</b></td></tr>
                ${tpl.showTransport ? `
                  <tr><td>E-way Bill number<br><b>${t.eway || '-'}</b></td><td>Place of Supply<br><b>${p.state || f.state}</b></td></tr>
                  <tr><td>Transport Name<br><b>${t.transport || '-'}</b></td><td>Vehicle<br><b>${t.veh || '-'}</b></td></tr>
                  <tr><td>NAG<br><b>${t.nag || '-'}</b></td><td>Delivery location<br><b>${t.deliv || '-'}</b></td></tr>
                ` : `<tr><td>Place of Supply<br><b>${p.state || f.state}</b></td><td>Customer PO<br><b>${t.custPo || '-'}</b></td></tr>`}
              </table>
            </td>
          </tr>
          <tr>
            <td colspan="2">
              <span class="muted">Bill To</span><br>
              <b>${p.name || t.partyName}</b><br>
              ${p.addr || ''}<br>
              ${p.shipAddr ? 'Shipping Address: ' + p.shipAddr + '<br>' : ''}
              ${p.gstin ? 'GSTIN Number: <b>' + p.gstin + '</b><br>' : ''}
              State: ${p.state || f.state}
              ${partyCustomPrint ? '<br>' + partyCustomPrint : ''}
            </td>
          </tr>
        </table>

        <table class="inv-tbl">
          <tr>
            <th>No.</th><th>Item name</th>${tpl.showHsn ? '<th>HSN</th>' : ''}<th>Qty</th>
            ${tpl.showFreeCol ? '<th>Free</th>' : ''}<th>Unit</th>
            ${tpl.showGst && !hideChallanAmt ? '<th>GST</th>' : ''}
            ${tpl.showDiscCol && !hideChallanAmt ? '<th>Disc</th>' : ''}
            ${hideChallanAmt ? '' : '<th>Rate</th><th>Amount</th>'}
          </tr>
          ${itemRows}
          ${fillerRows}
          <tr>
            <th colspan="${tpl.showHsn ? 3 : 2}">Total</th>
            <th class="num">${t.items.reduce((s, l) => s + l.qty, 0)}</th>
            ${tpl.showFreeCol ? `<th class="num">${t.items.reduce((s, l) => s + (l.freeQty || 0), 0)}</th>` : ''}
            <th></th>
            ${tpl.showGst && !hideChallanAmt ? `<th class="num">&#8377;${t.taxTotal}</th>` : ''}
            ${tpl.showDiscCol && !hideChallanAmt ? '<th></th>' : ''}
            ${hideChallanAmt ? '' : `<th></th><th class="num">&#8377;${t.subTotal}</th>`}
          </tr>
        </table>
      </div>

      <div>
        ${hideChallanAmt ? '' : `
        <table class="inv-tbl">
          <tr>
            <td style="width:55%"><b>Invoice Amount In Words</b><br>${Reports.amountInWords(t.total)}</td>
            <td>
              Sub Total <b style="float:right">&#8377;${t.subTotal}</b><br>
              ${t.extra ? `${t.extraLabel || 'Extra'} <b style="float:right">&#8377;${t.extra}</b><br>` : ''}
              ${t.disc ? `Discount <b style="float:right">- &#8377;${t.disc}</b><br>` : ''}
              ${t.redeemPts ? `Loyalty Redeemed <b style="float:right">- &#8377;${t.redeemPts}</b><br>` : ''}
              ${t.tcsTdsAmt ? `${t.tcsTdsType} (${t.tcsTdsPct}%) <b style="float:right">${t.tcsTdsType==='TDS'?'- ':'+ '}&#8377;${t.tcsTdsAmt}</b><br>` : ''}
              ${t.roundDiff ? `Round Off <b style="float:right">&#8377;${t.roundDiff}</b><br>` : ''}
              <b>Total <span style="float:right;color:${tpl.accent}">&#8377;${t.total}</span></b>
            </td>
          </tr>
        </table>
        ${tpl.showGst ? `<table class="inv-tbl">${taxHeader}${hsnRows}
          <tr><th>Total</th><th class="num">&#8377;${t.taxableTotal}</th>${isInterstate ? `<th></th><th class="num">&#8377;${t.taxTotal}</th>` : `<th></th><th class="num">&#8377;${(t.taxTotal/2).toFixed(2)}</th><th></th><th class="num">&#8377;${(t.taxTotal/2).toFixed(2)}</th>`}<th class="num">&#8377;${t.taxTotal}</th></tr>
        </table>` : ''}`}

        <table class="inv-tbl">
          <tr>
            <td style="width:56%">
              <div style="display:flex;justify-content:space-between;align-items:center">
                <div>
                  ${tpl.showBank ? `<b>Bank Details</b><br>Name: ${f.bank || '-'}<br>Account No.: ${f.ac || '-'}<br>IFSC code: ${f.ifsc || '-'}<br>Account Holder's Name: ${f.name}` : ''}
                  ${tpl.showTerms && tpl.terms ? `<div style="margin-top:4px;font-size:0.88em;color:#444"><b>Terms:</b> ${tpl.terms.replace(/\n/g, ' | ')}</div>` : ''}
                </div>
                ${qrHtml}
              </div>
            </td>
            <td style="text-align:right;vertical-align:bottom">
              For: <b>${f.name}</b>
              ${sigImg}
              ${tpl.showSig ? '<b>Authorized Signatory</b>' : ''}
            </td>
          </tr>
        </table>
      </div>
    </div>`;
  },

  shareText() {
    const t = DB.firmTxns().find(x => x.id === this.curViewTxnId);
    const f = DB.activeFirm();
    if (!t || !f) return;
    const msg = `*${f.name}*\n${t.type} #${t.no} (${DB.fmtDate(t.date)})\nParty: ${t.partyName}\nTotal Amount: Rs.${t.total}\nThank you!`;
    if (navigator.share) {
      navigator.share({ title: `${t.type} #${t.no}`, text: msg }).catch(() => {});
    } else if (navigator.clipboard) {
      navigator.clipboard.writeText(msg).then(() => alert('Summary copied!'));
    } else { alert(msg); }
  }
};


/* === v31: Party-to-Party Transfer & Cash In-Hand Adjustment === */
Vouchers.openPartyTransfer = function() {
  const parties = DB.firmParties();
  if (parties.length < 2) return alert('Kam se kam 2 parties add honi chahiye!');
  const opts = parties.map(p => `<option value="${p.id}">${p.name} (Bal: ₹${DB.fmtNum(p.bal)})</option>`).join('');
  $('p2pFrom').innerHTML = opts;
  $('p2pTo').innerHTML = opts;
  if (parties.length > 1) $('p2pTo').selectedIndex = 1;
  $('p2pAmt').value = '';
  $('p2pDate').value = DB.today();
  $('p2pNote').value = '';
  UI.openModal('p2pModal');
};

Vouchers.savePartyTransfer = function() {
  const fromId = Number($('p2pFrom').value);
  const toId = Number($('p2pTo').value);
  const amt = Number($('p2pAmt').value || 0);
  const date = $('p2pDate').value || DB.today();
  const note = $('p2pNote').value.trim();
  if (!fromId || !toId || fromId === toId) return alert('Alag-alag From Party aur To Party chunein!');
  if (amt <= 0) return alert('Sahi Amount enter karein!');
  const pFrom = DB.firmParties().find(p => p.id === fromId);
  const pTo = DB.firmParties().find(p => p.id === toId);
  if (!pFrom || !pTo) return alert('Party nahi mili');

  // Reduce receivable from pFrom, increase receivable from pTo (journal transfer)
  pFrom.bal = Number(pFrom.bal || 0) - amt;
  pTo.bal = Number(pTo.bal || 0) + amt;
  pFrom.lastDate = date;
  pTo.lastDate = date;

  DB.state.txns.push({
    id: Date.now(),
    firmId: DB.state.activeFirmId,
    type: 'PartyTransfer',
    date,
    partyId: fromId,
    partyName: `${pFrom.name} → ${pTo.name}`,
    toPartyId: toId,
    toPartyName: pTo.name,
    total: amt,
    mode: 'Transfer',
    note: note || 'Party-to-Party Transfer'
  });
  DB.logAudit('PartyTransfer', `${pFrom.name} -> ${pTo.name}: ₹${amt}`);
  UI.closeAll();
  DB.save();
  alert('Party-to-Party Transfer save ho gaya!');
};

Vouchers.calcCashInHand = function() {
  let cash = 0;
  DB.firmTxns().forEach(t => {
    const mode = String(t.mode || '');
    const isCash = mode === 'Cash' || !mode;
    if (t.type === 'CashAdjust') {
      cash += (t.adjType === 'reduce' ? -Number(t.total || 0) : Number(t.total || 0));
    } else if (t.type === 'Payment-In' && isCash) {
      cash += Number(t.total || 0);
    } else if (t.type === 'Payment-Out' && isCash) {
      cash -= Number(t.total || 0);
    } else if (t.type === 'Expense' && isCash) {
      cash -= Number(t.total || 0);
    } else if (t.type === 'OtherIncome' && isCash) {
      cash += Number(t.total || 0);
    } else if (t.type === 'Sale' && isCash && Number(t.paid || 0) > 0) {
      cash += Number(t.paid || 0);
    } else if (t.type === 'Purchase' && isCash && Number(t.paid || 0) > 0) {
      cash -= Number(t.paid || 0);
    }
  });
  return cash;
};

Vouchers.openCashAdjust = function() {
  const cur = this.calcCashInHand();
  $('curCashHandVal').innerHTML = '&#8377; ' + DB.fmtNum(cur);
  $('caType').value = 'add';
  $('caAmt').value = '';
  $('caDate').value = DB.today();
  $('caNote').value = '';

  const adjs = DB.firmTxns().filter(t => t.type === 'CashAdjust').slice().reverse();
  $('cashAdjHistory').innerHTML = adjs.map(a => `
    <div style="display:flex;justify-content:space-between;padding:6px 4px;border-bottom:1px solid #f1f5f9;font-size:12px">
      <div><b>${a.adjType === 'reduce' ? 'Reduce (-)' : 'Add (+)'}</b> &bull; ${DB.fmtDate(a.date)}<br><span class="muted">${a.note || ''}</span></div>
      <div style="font-weight:700" class="${a.adjType === 'reduce' ? 'red' : 'green'}">${a.adjType === 'reduce' ? '-' : '+'} &#8377;${DB.fmtNum(a.total)}</div>
    </div>`).join('') || '<div class="muted" style="font-size:11.5px;padding:6px">Abhi koi manual cash adjustment nahi hai.</div>';
  UI.openModal('cashAdjModal');
};

Vouchers.saveCashAdjust = function() {
  const adjType = $('caType').value;
  const amt = Number($('caAmt').value || 0);
  const date = $('caDate').value || DB.today();
  const note = $('caNote').value.trim();
  if (amt <= 0) return alert('Sahi Amount enter karein!');
  DB.state.txns.push({
    id: Date.now(),
    firmId: DB.state.activeFirmId,
    type: 'CashAdjust',
    adjType,
    date,
    partyName: adjType === 'reduce' ? 'Cash Reduced' : 'Cash Added',
    total: amt,
    mode: 'Cash',
    note: note || 'Manual Cash Adjustment'
  });
  DB.logAudit('CashAdjust', `${adjType}: ₹${amt} (${note})`);
  UI.closeAll();
  DB.save();
  alert('Cash Adjustment save ho gaya!');
};
