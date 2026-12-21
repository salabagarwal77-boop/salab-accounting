const RateCard = {
  customRates: {},
  customDesc: {},
  excludedKeys: {},

  openBuilder() {
    if (!DB.activeFirm()) return Company.openAddFirm(true);
    const items = DB.firmItems();
    if (!items.length) return alert('Rate Card banane ke liye pehle kam se kam 1 item add karein');
    const parties = DB.firmParties();
    UI.openModal('utilModal');
    if ($('utilPrintBtn')) $('utilPrintBtn').style.display = 'none';
    $('utilTitle').textContent = 'Customised Rate Card / Price List PDF';
    const chk = (id, lbl, val) => `<label style="display:flex;align-items:center;gap:6px;font-size:12px;padding:3px 0"><input type="checkbox" id="${id}" ${val?'checked':''}> ${lbl}</label>`;

    $('utilBody').innerHTML = `
      <input class="inp" id="rcTitle" value="PRODUCT RATE LIST (ALL INCLUSIVE GST)" placeholder="Rate Card Heading">
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Price Tier</label>
          <select class="inp" id="rcTier" onchange="RateCard.renderEditableList()">
            <option value="sale">Retail Sale Price</option>
            <option value="whole">Wholesale Price</option>
          </select>
        </div>
        <div>
          <label class="muted" style="font-size:11px">GST Rate Display</label>
          <select class="inp" id="rcGstMode" onchange="RateCard.renderEditableList()">
            <option value="incl">All-Inclusive GST Rate</option>
            <option value="base">Base Rate + GST % Alag</option>
          </select>
        </div>
      </div>
      <div class="grid2">
        <div>
          <label class="muted" style="font-size:11px">Party-Specific Rates (Optional)</label>
          <select class="inp" id="rcParty" onchange="RateCard.renderEditableList()">
            <option value="">General Rate Card (All Parties)</option>
            ${parties.map(p => `<option value="${p.id}">${p.name}</option>`).join('')}
          </select>
        </div>
        <div>
          <label class="muted" style="font-size:11px">Category Filter</label>
          <select class="inp" id="rcCat" onchange="RateCard.renderEditableList()">
            <option value="all">All Items</option>
            <option value="Goods">Goods Only</option>
            <option value="Service">Services Only</option>
          </select>
        </div>
      </div>

      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:8px;padding:8px;margin-bottom:8px">
        <div style="display:flex;justify-content:space-between;align-items:center">
          <b style="font-size:11.5px;color:var(--blue)">SELECT ITEMS, EDIT RATES &amp; REMARKS</b>
          <span class="muted" style="font-size:10px">Uncheck to hide from PDF</span>
        </div>
        <div id="rcEditableRows" style="max-height:220px;overflow-y:auto;margin-top:6px"></div>
      </div>

      <div style="background:#f8fafc;border:1px solid var(--border);border-radius:8px;padding:8px;margin-bottom:8px">
        <b style="font-size:11.5px;color:var(--blue)">COLUMNS TO INCLUDE IN PDF</b>
        <div class="grid2" style="margin-top:4px">
          ${chk('rcColCode', 'Item Code / SKU', false)}
          ${chk('rcColSize', 'Size / Remarks Column', true)}
          ${chk('rcColHsn', 'HSN Code', false)}
          ${chk('rcColUnit', 'Packing / Unit', true)}
          ${chk('rcColSecRate', 'Secondary Unit Rate (Pcs)', false)}
          ${chk('rcColGst', 'GST % Column', false)}
          ${chk('rcColMrp', 'MRP Column', false)}
          ${chk('rcColLogo', 'Show Firm Logo', true)}
        </div>
      </div>
      <input class="inp" id="rcFooter" value="Rates are inclusive of GST. Subject to change without prior notice." placeholder="Footer / Validity Note">
      <button class="btn-full" style="background:var(--red)" onclick="RateCard.generatePreview()">Generate Rate Card PDF Preview</button>
    `;
    this.customRates = {};
    this.customDesc = {};
    this.excludedKeys = {};
    this.renderEditableList();
  },

  toggleKey(key, checked) {
    if (checked) delete this.excludedKeys[key];
    else this.excludedKeys[key] = true;
  },

  renderEditableList() {
    const tier = $('rcTier').value;
    const pid = Number($('rcParty').value) || null;
    const cat = $('rcCat').value;
    const items = DB.firmItems().filter(i => cat === 'all' || (i.type || 'Goods') === cat);

    $('rcEditableRows').innerHTML = items.map(it => {
      if (it.variants && it.variants.length) {
        return it.variants.map(v => {
          const rKey = `${it.id}__${v.name}`;
          const safeKey = String(rKey).replace(/'/g, "");
          const isChecked = !this.excludedKeys[rKey];
          let baseRate = (tier === 'whole' && v.wholeRate > 0) ? v.wholeRate : (v.saleRate || ((tier === 'whole' && it.wholeRate > 0) ? it.wholeRate : it.saleRate));
          if (pid && DB.state.partyRates[`${pid}_${rKey}`]) baseRate = DB.state.partyRates[`${pid}_${rKey}`];
          else if (pid && DB.state.partyRates[`${pid}_${it.id}`]) baseRate = DB.state.partyRates[`${pid}_${it.id}`];
          const curVal = this.customRates[rKey] !== undefined ? this.customRates[rKey] : baseRate;
          const curDesc = this.customDesc[rKey] !== undefined ? this.customDesc[rKey] : '';
          return `<div style="padding:5px 0;border-bottom:1px dashed #e2e8f0;font-size:12px">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
              <label style="display:flex;align-items:center;gap:5px;flex:1;cursor:pointer;margin:0">
                <input type="checkbox" ${isChecked?'checked':''} onchange="RateCard.toggleKey('${safeKey}', this.checked)">
                <span><b>${it.name}</b> <span class="badge-blue" style="font-size:10px">Size: ${v.name}</span></span>
              </label>
              <input type="number" step="any" value="${curVal}" placeholder="Rate" style="width:76px;padding:4px 6px;border:1px solid #cbd5e1;border-radius:6px;text-align:right;font-weight:700"
                oninput="RateCard.customRates['${safeKey}']=Number(this.value)||0">
            </div>
            <input type="text" value="${curDesc}" placeholder="Remarks / Description (optional, e.g. GST Included)" style="width:100%;margin-top:4px;padding:3px 6px;font-size:11px;border:1px solid #e2e8f0;border-radius:5px"
              oninput="RateCard.customDesc['${safeKey}']=this.value">
          </div>`;
        }).join('');
      }
      const rKey = String(it.id);
      const isChecked = !this.excludedKeys[rKey];
      let baseRate = (tier === 'whole' && it.wholeRate > 0) ? it.wholeRate : it.saleRate;
      if (pid && DB.state.partyRates[`${pid}_${it.id}`]) baseRate = DB.state.partyRates[`${pid}_${it.id}`];
      const curVal = this.customRates[it.id] !== undefined ? this.customRates[it.id] : baseRate;
      const curDesc = this.customDesc[rKey] !== undefined ? this.customDesc[rKey] : '';
      return `<div style="padding:5px 0;border-bottom:1px dashed #e2e8f0;font-size:12px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
          <label style="display:flex;align-items:center;gap:5px;flex:1;cursor:pointer;margin:0">
            <input type="checkbox" ${isChecked?'checked':''} onchange="RateCard.toggleKey('${rKey}', this.checked)">
            <span><b>${it.name}</b> <span class="muted">(${it.unit})</span></span>
          </label>
          <input type="number" step="any" value="${curVal}" placeholder="Rate" style="width:76px;padding:4px 6px;border:1px solid #cbd5e1;border-radius:6px;text-align:right;font-weight:700"
            oninput="RateCard.customRates[${it.id}]=Number(this.value)||0">
        </div>
        <input type="text" value="${curDesc}" placeholder="Remarks / Description (optional, e.g. GST Included)" style="width:100%;margin-top:4px;padding:3px 6px;font-size:11px;border:1px solid #e2e8f0;border-radius:5px"
          oninput="RateCard.customDesc['${rKey}']=this.value">
      </div>`;
    }).join('');
  },

  generatePreview() {
    const f = DB.activeFirm();
    const title = $('rcTitle').value.trim() || 'WHOLESALE RATE LIST';
    const tier = $('rcTier').value;
    const gstMode = $('rcGstMode').value;
    const pid = Number($('rcParty').value) || null;
    const cat = $('rcCat').value;

    const cCode = $('rcColCode').checked;
    const cRemarks = $('rcColSize').checked;
    const cHsn = $('rcColHsn').checked;
    const cUnit = $('rcColUnit').checked;
    const cSec = $('rcColSecRate').checked;
    const cGst = $('rcColGst').checked;
    const cMrp = $('rcColMrp').checked;
    const cLogo = $('rcColLogo').checked;
    const footerNote = $('rcFooter').value.trim();

    const items = DB.firmItems().filter(i => cat === 'all' || (i.type || 'Goods') === cat);
    const partyObj = pid ? DB.firmParties().find(p => p.id === pid) : null;

    const colCount = 3 + (cRemarks ? 1 : 0) + (cHsn ? 1 : 0) + (cGst ? 1 : 0) + (cMrp ? 1 : 0) + (cSec ? 1 : 0);

    const rowsHtml = items.map(it => {
      const packingTxt = it.unit + (it.secUnit && it.conv ? ` (${it.conv} ${it.secUnit})` : '');
      const hdrRight = [
        cCode && it.code ? `Code: ${it.code}` : '',
        it.desc ? it.desc : '',
        cHsn && it.hsn ? `HSN: ${it.hsn}` : ''
      ].filter(Boolean).join(' &bull; ');

      let bodyRows = '';
      if (it.variants && it.variants.length) {
        const includedVars = it.variants.filter(v => !this.excludedKeys[`${it.id}__${v.name}`]);
        if (!includedVars.length) return '';

        const rateGroups = [];
        includedVars.forEach(v => {
          const rKey = `${it.id}__${v.name}`;
          let rate = (tier === 'whole' && v.wholeRate > 0) ? v.wholeRate : (v.saleRate || ((tier === 'whole' && it.wholeRate > 0) ? it.wholeRate : it.saleRate));
          if (pid && DB.state.partyRates[`${pid}_${rKey}`]) rate = DB.state.partyRates[`${pid}_${rKey}`];
          else if (pid && DB.state.partyRates[`${pid}_${it.id}`]) rate = DB.state.partyRates[`${pid}_${it.id}`];
          if (this.customRates[rKey] !== undefined) rate = this.customRates[rKey];
          const dispRate = gstMode === 'incl' ? rate : +(rate / (1 + (it.gst || 0) / 100)).toFixed(2);
          const desc = (this.customDesc[rKey] || '').trim();

          const existing = rateGroups.find(g => Number(g.rate) === Number(dispRate) && g.desc === desc);
          if (existing) {
            existing.sizes.push(v.name);
            if (!existing.mrp && v.mrp) existing.mrp = v.mrp;
          } else {
            rateGroups.push({ rate: dispRate, sizes: [v.name], mrp: v.mrp || it.mrp || '', desc });
          }
        });

        bodyRows = rateGroups.map(g => {
          const secTxt = (it.secUnit && it.conv > 0) ? `&#8377;${(g.rate / it.conv).toFixed(2)} / ${it.secUnit}` : '-';
          const remarkTxt = g.desc || (gstMode === 'incl' ? 'GST Included' : 'GST Extra');
          return `<tr>
            <td><b>${g.sizes.join(', ')}</b></td>
            <td style="text-align:right;font-weight:800;font-size:12px">&#8377;${g.rate}</td>
            <td>${cUnit ? packingTxt : '-'}</td>
            ${cRemarks ? `<td style="color:#475569">${remarkTxt}</td>` : ''}
            ${cHsn ? `<td>${it.hsn || '-'}</td>` : ''}
            ${cGst ? `<td style="text-align:center">${it.gst}%</td>` : ''}
            ${cMrp ? `<td style="text-align:right">${g.mrp ? '&#8377;' + g.mrp : '-'}</td>` : ''}
            ${cSec ? `<td style="text-align:right">${secTxt}</td>` : ''}
          </tr>`;
        }).join('');
      } else {
        const rKey = String(it.id);
        if (this.excludedKeys[rKey]) return '';
        let rate = (tier === 'whole' && it.wholeRate > 0) ? it.wholeRate : it.saleRate;
        if (pid && DB.state.partyRates[`${pid}_${it.id}`]) rate = DB.state.partyRates[`${pid}_${it.id}`];
        if (this.customRates[it.id] !== undefined) rate = this.customRates[it.id];
        const dispRate = gstMode === 'incl' ? rate : +(rate / (1 + (it.gst || 0) / 100)).toFixed(2);
        const secTxt = (it.secUnit && it.conv > 0) ? `&#8377;${(dispRate / it.conv).toFixed(2)} / ${it.secUnit}` : '-';
        const remarkTxt = (this.customDesc[rKey] || '').trim() || (gstMode === 'incl' ? 'GST Included' : 'GST Extra');
        bodyRows = `<tr>
          <td>Standard${it.desc ? ' (' + it.desc + ')' : ''}</td>
          <td style="text-align:right;font-weight:800;font-size:12px">&#8377;${dispRate}</td>
          <td>${cUnit ? packingTxt : '-'}</td>
          ${cRemarks ? `<td style="color:#475569">${remarkTxt}</td>` : ''}
          ${cHsn ? `<td>${it.hsn || '-'}</td>` : ''}
          ${cGst ? `<td style="text-align:center">${it.gst}%</td>` : ''}
          ${cMrp ? `<td style="text-align:right">${it.mrp ? '&#8377;' + it.mrp : '-'}</td>` : ''}
          ${cSec ? `<td style="text-align:right">${secTxt}</td>` : ''}
        </tr>`;
      }

      return `<tr class="rc-item-hdr"><td colspan="${colCount}">${it.name}${hdrRight ? ` <span style="font-weight:500;color:#9f1239;font-size:10.5px">&mdash; ${hdrRight}</span>` : ''}</td></tr>` + bodyRows;
    }).join('');

    UI.openModal('previewModal');
    $('prevModalTitle').textContent = 'Rate Card PDF Preview';
    $('prevThemeSel').style.display = 'none';
    $('prevCopySel').style.display = 'none';
    $('prevActionRow').innerHTML = `<button class="btn-pill-blue" onclick="RateCard.openBuilder()">&lsaquo; Edit Rate Card &amp; Rates</button>`;

    const logoHtml = (cLogo && f.logo)
      ? `<img src="${f.logo}" style="width:48px;height:48px;object-fit:contain;border-radius:6px;margin-right:10px">` : '';

    $('printArea').innerHTML = `<div class="ratecard-sheet" style="background:#fff;padding:10px;color:#0f172a">
      <div style="border-bottom:2px solid #0f172a;padding-bottom:8px;margin-bottom:8px;display:flex;justify-content:space-between;align-items:flex-end">
        <div style="display:flex;align-items:center">
          ${logoHtml}
          <div>
            <div style="font-size:18px;font-weight:900;color:#0f172a;letter-spacing:0.3px">${f.name}</div>
            <div style="font-size:10.5px;color:#9f1239;font-weight:700;text-transform:uppercase">${title}</div>
            ${f.addr || f.phone ? `<div style="font-size:9.5px;color:#475569">${f.addr || ''} ${f.phone ? '| Ph: ' + f.phone : ''}</div>` : ''}
          </div>
        </div>
        <div style="text-align:right;font-size:10px;color:#334155">
          <b>Tax Status:</b> ${gstMode === 'incl' ? 'All Rates GST Included' : 'Base Rate + GST Extra'}<br>
          <b>Date:</b> ${DB.fmtDate(DB.today())}
          ${partyObj ? '<br><b>Party:</b> ' + partyObj.name : ''}
        </div>
      </div>

      ${footerNote ? `<div style="border-left:3px solid #9f1239;background:#f8fafc;padding:6px 9px;font-size:10px;color:#334155;margin-bottom:8px">${footerNote}</div>` : ''}

      <table class="rc-tbl">
        <thead>
          <tr>
            <th style="width:22%">Size</th>
            <th style="width:13%;text-align:right">Rate (&#8377;)</th>
            <th style="width:20%">Packing</th>
            ${cRemarks ? '<th style="width:25%">Size-wise Rate Difference / Remarks</th>' : ''}
            ${cHsn ? '<th style="width:10%">HSN</th>' : ''}
            ${cGst ? '<th style="width:8%;text-align:center">GST</th>' : ''}
            ${cMrp ? '<th style="width:10%;text-align:right">MRP</th>' : ''}
            ${cSec ? '<th style="width:12%;text-align:right">Per Pcs</th>' : ''}
          </tr>
        </thead>
        <tbody>
          ${rowsHtml}
        </tbody>
      </table>

      <div style="margin-top:12px;padding-top:6px;border-top:1px solid #cbd5e1;font-size:10px;color:#475569;page-break-inside:avoid">
        ${f.name} &bull; ${gstMode === 'incl' ? 'All Rates GST Included' : 'GST Extra as Applicable'}
      </div>
    </div>`;
  }
};
