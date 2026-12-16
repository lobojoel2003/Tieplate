/* Tieplate roadmaster dashboard. No build step: plain JavaScript and Leaflet. */
(() => {
  'use strict';

  const COLORS = { OK: '#2e7d32', DUE: '#c99200', DUE_SOON: '#e8710a', OVERDUE: '#c62828', NEVER: '#c62828', BEFORE_USE: '#5c6bc0' };
  const $ = (sel) => document.querySelector(sel);
  const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mp = (t) => (t / 1000).toFixed(2);
  const fmtTime = (iso) => new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
  const fmtDate = (d) => new Date(d + 'T12:00:00').toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' });

  let token = sessionStorage.getItem('tieplate.token');
  let config = { tileUrl: '', tileAttribution: '', version: '', demo: false };
  let map = null;
  let layers = null;
  let state = null;
  const featureIndex = new Map();

  async function api(path, opts = {}) {
    const res = await fetch('/api/v1' + path, {
      ...opts,
      headers: { ...(opts.body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(opts.headers || {}) },
    });
    if (res.status === 401 && path !== '/auth/login') { signOut(); throw new Error('Signed out'); }
    if (!res.ok) {
      let msg = res.statusText;
      try { msg = (await res.json()).error || msg; } catch (_) { /* not JSON */ }
      throw new Error(msg);
    }
    return opts.raw ? res : res.json();
  }

  // ---------------------------------------------------------------- sign in
  async function boot() {
    config = await (await fetch('/api/v1/web-config')).json();
    $('#login-version').textContent = 'Tieplate ' + config.version;
    $('#demo-hint').hidden = !config.demo;
    if (token) {
      try { await showApp(await api('/me')); return; } catch (_) { token = null; }
    }
    $('#login').hidden = false;
  }

  $('#login-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    $('#login-error').hidden = true;
    try {
      const r = await api('/auth/login', { method: 'POST', body: JSON.stringify({ username: f.get('username'), password: f.get('password') }) });
      token = r.token;
      sessionStorage.setItem('tieplate.token', token);
      $('#login').hidden = true;
      await showApp(r.user);
    } catch (err) {
      $('#login-error').textContent = err.message;
      $('#login-error').hidden = false;
    }
  });

  function signOut() {
    if (token) fetch('/api/v1/auth/logout', { method: 'POST', headers: { Authorization: 'Bearer ' + token } }).catch(() => {});
    token = null;
    sessionStorage.removeItem('tieplate.token');
    location.reload();
  }
  $('#logout').addEventListener('click', signOut);

  async function showApp(user) {
    $('#app').hidden = false;
    $('#user-name').textContent = user.displayName;
    $('#rr-name').textContent = user.railroadName;
    initMap();
    await refresh();
    verifyLedger();
    setInterval(refresh, 60_000);
  }

  // ---------------------------------------------------------------- data
  async function refresh() {
    const [st, geo, recs] = await Promise.all([api('/state'), api('/map'), api('/inspections')]);
    state = st;
    $('#rr-today').textContent = 'Today ' + fmtDate(st.today);
    const s = st.summary;
    $('#k-overdue').textContent = s.overdue;
    $('#k-due').textContent = s.dueSoon + s.due + s.beforeUse;
    $('#k-defects').textContent = s.openDefects;
    $('#k-slow').textContent = s.slowOrders;
    renderSegments(st);
    renderDefects(st);
    renderRecords(recs);
    drawMap(geo);
    if (!$('#ex-from').value) {
      const to = new Date(st.today + 'T12:00:00');
      const from = new Date(to); from.setDate(from.getDate() - 30);
      $('#ex-to').value = st.today;
      $('#ex-from').value = from.toISOString().slice(0, 10);
    }
  }

  async function verifyLedger() {
    const b = $('#ledger-badge');
    b.className = 'ledger-badge';
    b.textContent = 'Checking ledger…';
    try {
      const r = await api('/ledger/verify');
      const ok = r.chain.ok && r.signatureProblems.length === 0 && r.deviceChainProblems.length === 0;
      b.classList.add(ok ? 'ok' : 'bad');
      b.textContent = ok ? `Ledger verified · ${r.chain.entries} records` : 'Ledger problem';
      b.title = ok ? 'Head of chain ' + r.chain.headHash : [...r.chain.problems, ...r.signatureProblems, ...r.deviceChainProblems].join('\n');
    } catch (err) {
      b.classList.add('bad');
      b.textContent = 'Ledger check failed';
    }
  }
  $('#ledger-badge').addEventListener('click', verifyLedger);

  // ---------------------------------------------------------------- lists
  const ORDER = ['OVERDUE', 'NEVER', 'DUE_SOON', 'BEFORE_USE', 'DUE', 'OK'];

  const STATE_LABEL = { OK: 'Inspected', DUE: 'Due', DUE_SOON: 'Due soon', OVERDUE: 'Overdue', NEVER: 'Never inspected', BEFORE_USE: 'Before use' };
  const FREQ = { WEEKLY: 'Weekly', TWICE_WEEKLY: 'Twice weekly', MONTHLY: 'Monthly', SWITCHES_MONTHLY: 'Monthly' };

  function scheduleLine(t, what) {
    const last = t.lastInspected ? fmtDate(t.lastInspected) : 'never';
    return `${what} ${FREQ[t.frequency].toLowerCase()} · last ${last}`;
  }

  function renderSegments(st) {
    const rows = [...st.segments].sort((a, b) => ORDER.indexOf(a.worst) - ORDER.indexOf(b.worst));
    $('#tab-segments').innerHTML = rows.map((s) => {
      const t = s.track;
      const sw = s.switches;
      const drivenBySwitches = sw && ORDER.indexOf(sw.state) < ORDER.indexOf(t.state);
      const lead = drivenBySwitches ? sw : t;
      const when = s.worst === 'OK' ? `Next from ${fmtDate(t.earliestNext)}`
        : s.worst === 'BEFORE_USE' ? 'Before next use'
        : lead.dueBy ? `Due by ${fmtDate(lead.dueBy)}` : '';
      return `<div class="item" data-seg="${esc(s.segment.id)}">
        <div class="bar" style="background:${COLORS[s.worst]}"></div>
        <div><div class="t">${esc(s.segment.name)}</div>
          <div class="s">${esc(s.segment.trackName)} · ${esc(classLabel(s.segment.trackClass))} · MP ${mp(s.segment.fromMp)}–${mp(s.segment.toMp)}</div>
          <div class="s">${esc(scheduleLine(t, 'Track'))}</div>
          ${sw ? `<div class="s">${esc(scheduleLine(sw, `${s.segment.turnouts} switch${s.segment.turnouts > 1 ? 'es' : ''}`))}</div>` : ''}</div>
        <div class="r"><span class="pill st-${s.worst}">${drivenBySwitches ? 'Switches ' + STATE_LABEL[s.worst].toLowerCase() : STATE_LABEL[s.worst]}</span>
          <div style="margin-top:6px">${esc(when)}</div></div>
      </div>`;
    }).join('');
    document.querySelectorAll('[data-seg]').forEach((el) => el.addEventListener('click', () => focusFeature('seg:' + el.dataset.seg)));
  }

  function renderDefects(st) {
    if (!st.openDefects.length) { $('#tab-defects').innerHTML = '<p class="empty">No open defects.</p>'; return; }
    $('#tab-defects').innerHTML = st.openDefects.map((o) => {
      const d = o.deviation;
      const mph = d.remedy.freightMph != null && d.remedy.type !== 'REPAIRED' ? `<div class="mph">${d.remedy.freightMph} mph</div>` : '';
      const review = d.remedy.railCodes.length ? `<span class="tag">213.113 ${esc(d.remedy.railCodes.join(' + '))}</span>` : '';
      return `<div class="item" data-def="${esc(d.id)}" data-rec="${esc(o.recordId)}">
        <div class="bar" style="background:${mph ? '#e8710a' : '#c62828'}"></div>
        <div><div class="t">MP ${mp(d.milepost)} · ${esc(d.title)}${review}</div>
          <div class="s">${esc(d.remedy.description)}</div>
          <div class="s">${esc(d.cfr)} · found ${fmtDate(o.inspectionDate)} by ${esc(o.inspector)}${d.remedy.dueDate ? ' · due ' + fmtDate(d.remedy.dueDate) : ''}</div></div>
        <div class="r">${mph}${d.measurement ? esc(d.measurement.display) : ''}</div>
      </div>`;
    }).join('');
    document.querySelectorAll('[data-def]').forEach((el) => el.addEventListener('click', () => { focusFeature('def:' + el.dataset.def); openRecord(el.dataset.rec); }));
  }

  function renderRecords(list) {
    if (!list.length) { $('#tab-records').innerHTML = '<p class="empty">No records yet.</p>'; return; }
    $('#tab-records').innerHTML = list.map((r) => `<div class="item" data-rec="${esc(r.recordId)}">
        <div class="bar" style="background:${r.deviations ? '#e8710a' : '#2e7d32'}"></div>
        <div><div class="t">${fmtDate(r.date)} · ${esc(r.lineName)}, ${esc(r.trackName)}</div>
          <div class="s">${esc(r.type)} · MP ${mp(r.fromMp)}–${mp(r.toMp)} · ${esc(r.inspector)}</div>
          ${r.notes.map((n) => `<div class="s warn">${esc(n)}</div>`).join('')}</div>
        <div class="r">${r.deviations ? `${r.deviations} deviation${r.deviations > 1 ? 's' : ''}` : 'No exceptions'}${r.amendments ? `<div><span class="tag">${r.amendments} amendment${r.amendments > 1 ? 's' : ''}</span></div>` : ''}</div>
      </div>`).join('');
    document.querySelectorAll('#tab-records [data-rec]').forEach((el) => el.addEventListener('click', () => openRecord(el.dataset.rec)));
  }

  const classLabel = (c) => (c === 'EXCEPTED' ? 'Excepted' : 'Class ' + String(c).replace('CLASS_', ''));

  // tabs
  function selectTab(name) {
    document.querySelectorAll('.tabs button').forEach((b) => b.classList.toggle('active', b.dataset.tab === name));
    document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.id === 'tab-' + name));
  }
  document.querySelectorAll('[data-tab]').forEach((b) => b.addEventListener('click', () => selectTab(b.dataset.tab)));

  // ---------------------------------------------------------------- map
  function initMap() {
    if (map) return;
    map = L.map('map', { zoomControl: true, attributionControl: true, zoomSnap: 0.25 });
    if (config.tileUrl) L.tileLayer(config.tileUrl, { maxZoom: 19, attribution: config.tileAttribution }).addTo(map);
    map.attributionControl.setPrefix('Tieplate · Leaflet');
    layers = L.layerGroup().addTo(map);
    const legend = L.control({ position: 'bottomleft' });
    legend.onAdd = () => {
      const div = L.DomUtil.create('div', 'legend');
      div.innerHTML = `<div><i style="background:${COLORS.OK}"></i>Inspected</div>
        <div><i style="background:${COLORS.DUE}"></i>Due</div><div><i style="background:${COLORS.DUE_SOON}"></i>Due soon</div>
        <div><i style="background:${COLORS.OVERDUE}"></i>Overdue</div><div><i style="background:${COLORS.BEFORE_USE}"></i>Inspect before use</div>
        <div><i style="background:repeating-linear-gradient(90deg,#e8710a 0 6px,transparent 6px 9px)"></i>Slow order</div>
        <div><span class="dot"></span>Open defect</div>`;
      return div;
    };
    legend.addTo(map);
  }

  function drawMap(geo) {
    layers.clearLayers();
    featureIndex.clear();
    const all = L.featureGroup();
    const byKind = (k) => geo.features.filter((f) => f.properties.kind === k);
    byKind('line').forEach((f) => L.geoJSON(f, { style: { color: '#1b2b36', weight: 9, opacity: 0.85, lineCap: 'round' } }).addTo(layers).addTo(all));
    byKind('segment').forEach((f) => {
      const p = f.properties;
      const siding = p.trackType !== 'Main track';
      const layer = L.geoJSON(f, {
        style: { color: COLORS[p.state], weight: siding ? 4 : 6, opacity: 1, lineCap: 'round', dashArray: siding ? '1 7' : null },
      }).bindPopup(`<div class="popup"><h4>${esc(p.name)}</h4><p>${esc(p.track)} · ${esc(p.trackClass)} · MP ${esc(p.fromMp)}–${esc(p.toMp)}</p>
        <p><span class="pill st-${esc(p.state)}">${esc(p.stateLabel)}</span> ${esc(p.note)}</p><p class="muted">${esc(p.frequency)}</p></div>`);
      layer.addTo(layers);
      featureIndex.set('seg:' + p.id, layer);
    });
    byKind('slow_order').forEach((f) => {
      L.geoJSON(f, { style: { color: '#e8710a', weight: 14, opacity: 0.55, dashArray: '6 5', lineCap: 'butt' } }).addTo(layers);
    });
    byKind('milepost').forEach((f) => {
      const [lon, lat] = f.geometry.coordinates;
      L.circleMarker([lat, lon], { radius: 2.5, color: '#5b6770', weight: 1, fillColor: '#fff', fillOpacity: 1 })
        .bindTooltip(esc(f.properties.label), { permanent: true, direction: 'right', className: 'mp-label', offset: [4, 0] })
        .addTo(layers);
    });
    byKind('defect').forEach((f) => {
      const p = f.properties;
      const [lon, lat] = f.geometry.coordinates;
      const m = L.circleMarker([lat, lon], { radius: 8, color: '#fff', weight: 2.5, fillColor: p.mph != null ? '#e8710a' : '#c62828', fillOpacity: 1 })
        .bindPopup(`<div class="popup"><h4>MP ${esc(p.milepost)} · ${esc(p.title)}</h4><p>${esc(p.remedy)}</p>
          <p class="muted">${esc(p.cfr)} · found ${esc(p.found)} by ${esc(p.inspector)}</p>
          <p><a href="#" data-open="${esc(p.recordId)}">Open the signed record →</a></p></div>`);
      m.addTo(layers);
      featureIndex.set('def:' + p.id, m);
    });
    if (!map._tieplateFitted && all.getLayers().length) {
      map.fitBounds(all.getBounds(), { padding: [40, 40] });
      map._tieplateFitted = true;
    }
  }

  function focusFeature(key) {
    const l = featureIndex.get(key);
    if (!l) return;
    if (l.getBounds) map.fitBounds(l.getBounds(), { padding: [80, 80], maxZoom: 14 });
    else map.setView(l.getLatLng(), Math.max(map.getZoom(), 14));
    l.openPopup();
  }

  document.addEventListener('click', (e) => {
    const a = e.target.closest('[data-open]');
    if (a) { e.preventDefault(); openRecord(a.dataset.open); }
  });

  // ---------------------------------------------------------------- record
  let currentRecord = null;
  const TYPES = { TRACK: 'Track inspection (213.233)', SWITCHES: 'Switches, turnouts and crossings (213.235)', SPECIAL: 'Special inspection (213.239)' };
  const METHODS = { HI_RAIL: 'Hi-rail vehicle', ON_FOOT: 'On foot', HI_RAIL_AND_FOOT: 'Hi-rail and on foot' };

  /** Turns "deviations[<id>].milepost" into "Profile (62 ft chord) · milepost". */
  function fieldLabel(field, devs) {
    const m = /^deviations\[([^\]]+)\]\.(.+)$/.exec(field);
    if (!m) return field;
    const d = devs.find((x) => x.id === m[1]) || devs[Number(m[1])];
    return d ? `${d.title} · ${m[2]}` : field;
  }

  async function openRecord(id) {
    const d = await api('/records/' + id);
    currentRecord = id;
    const r = d.stored.record;
    const p = r.payload;
    $('#rec-title').textContent = r.kind === 'INSPECTION' ? `${fmtDate(p.date)} · ${p.lineName}, ${p.trackName}` : r.kind;
    $('#rec-pdf').hidden = r.kind !== 'INSPECTION';
    const devs = (p.deviations || []).slice().sort((a, b) => a.milepost - b.milepost);
    const closed = new Map(d.remediations.map((s) => [s.record.payload.deviationId, s.record.payload]));
    const devRows = devs.map((x) => {
      const c = closed.get(x.id);
      const status = x.remedy.type === 'REPAIRED' ? 'Repaired at inspection' : c ? `Closed ${esc(c.repairedOn)} by ${esc(c.author.name)}` : '<strong style="color:#c62828">Open</strong>';
      return `<tr><td>${mp(x.milepost)}</td><td><strong>${esc(x.title)}</strong><div class="muted">${esc(x.cfr)}${x.rail !== 'NOT_APPLICABLE' ? ' · ' + esc(x.rail.toLowerCase()) + ' rail' : ''}</div>
        ${x.note ? `<div class="muted">${esc(x.note)}</div>` : ''}</td><td>${x.measurement ? esc(x.measurement.display) : '—'}</td>
        <td>${esc(x.remedy.description)}${x.remedy.freightMph != null && !/mph/.test(x.remedy.description) ? ` <span class="mph">${x.remedy.freightMph} mph</span>` : ''}
        ${x.remedy.railCodes.length ? `<div class="muted">213.113 note ${esc(x.remedy.railCodes.join(' and '))}${x.remedy.dueDate ? ', due ' + esc(x.remedy.dueDate) : ''}</div>` : ''}
        <div class="muted">${status}</div></td></tr>`;
    }).join('');
    const amendments = d.amendments.length ? d.amendments.map((s) => {
      const a = s.record.payload;
      return `<div class="amend"><div class="who">${esc(a.author.name)} · ${fmtTime(a.amendedAt)}</div><div>${esc(a.reason)}</div>
        ${a.changes.map((c) => `<div class="chg">${esc(fieldLabel(c.field, devs))}: ${esc(c.from ?? '—')} → ${esc(c.to)}</div>`).join('')}
        <div class="hash" style="margin-top:6px">Amendment ${esc(s.record.recordHash.slice(0, 24))}… · key ${esc(s.record.keyId)}</div></div>`;
    }).join('') : '<p class="muted">No amendments. Corrections are added as separate signed amendments and never change this record.</p>';

    $('#rec-body').innerHTML = `
      <div class="card">
        <h3>Signed record <span class="locked">🔒 Locked ${fmtTime(r.signedAt)}</span></h3>
        <dl class="kv">
          <dt>Inspection</dt><dd>${esc(TYPES[p.type] || r.kind)} · ${esc(METHODS[p.method] || '')}</dd>
          <dt>Track</dt><dd>${esc(p.trackName)} (${esc(classLabel(p.trackClass))}) · MP ${mp(p.fromMp)}–${mp(p.toMp)}</dd>
          <dt>Tracks traversed</dt><dd>${esc((p.tracksTraversed || []).join(', ') || '—')}</dd>
          <dt>Inspector</dt><dd>${esc(p.inspector?.name)}${p.inspector?.qualification ? ' · ' + esc(p.inspector.qualification) : ''}</dd>
          <dt>Completed</dt><dd>${p.completedAt ? fmtTime(p.completedAt) : '—'}</dd>
          <dt>Received</dt><dd>${fmtTime(d.stored.receivedAt)} · ledger entry ${d.stored.seq}</dd>
        </dl>
        ${d.notes.map((n) => `<p class="warn">${esc(n)}</p>`).join('')}
        ${devs.length ? `<table class="devs"><thead><tr><th>MP</th><th>Deviation</th><th>Measured</th><th>Remedial action</th></tr></thead><tbody>${devRows}</tbody></table>`
          : `<p><span class="pill st-OK">No exceptions taken</span> ${esc(p.remarks || '')}</p>`}
      </div>
      <div>
        <div class="card"><h3>Amendments</h3>${amendments}</div>
        <div class="card" style="margin-top:14px"><h3>Integrity</h3>
          <p>${d.verification.ok ? '<span class="locked">✓ Signature and hashes verify</span>' : `<span class="warn">${esc(d.verification.problems.join('; '))}</span>`}</p>
          <div class="hash">Record ${esc(r.recordHash)}</div><div class="hash">Ledger ${esc(d.stored.entryHash)}</div>
          <div class="hash">Signed by ${esc(r.authorName)} · key ${esc(r.keyId)} · device ${esc(r.deviceId)} #${r.deviceSeq}</div>
        </div>
      </div>`;
    $('#record').showModal();
  }
  $('#rec-close').addEventListener('click', () => $('#record').close());
  $('#record').addEventListener('click', (e) => { if (e.target.id === 'record') $('#record').close(); });
  $('#rec-pdf').addEventListener('click', () => download(`/exports/records/${currentRecord}.pdf`));

  // ---------------------------------------------------------------- exports
  async function download(path) {
    const res = await api(path, { raw: true });
    const blob = await res.blob();
    const name = (res.headers.get('Content-Disposition') || '').match(/filename="?([^";]+)"?/)?.[1] || 'tieplate-export';
    const url = URL.createObjectURL(blob);
    const a = Object.assign(document.createElement('a'), { href: url, download: name });
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
  }
  document.querySelectorAll('[data-export]').forEach((b) => b.addEventListener('click', () => {
    const q = new URLSearchParams({ from: $('#ex-from').value, to: $('#ex-to').value });
    download(`/exports/${b.dataset.export}?${q}`).catch((err) => alert(err.message));
  }));

  boot();
})();
