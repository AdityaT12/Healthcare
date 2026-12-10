// HMS Console: a small, dependency-free front end for the HMS API.
// The token is kept in memory only (not localStorage), so closing the tab signs the user out.
(() => {
  let token = null;
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  async function api(path, options = {}) {
    const res = await fetch(path, {
      ...options,
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    });
    if (res.status === 401) { signOut(); throw new Error('Session ended. Sign in again.'); }
    const body = res.status === 204 ? null : await res.json().catch(() => null);
    if (!res.ok) throw new Error(body?.detail || res.statusText);
    return body;
  }

  function signOut() {
    token = null;
    $('app').hidden = true; $('who').hidden = true; $('login').hidden = false;
  }

  $('loginForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('loginError').textContent = '';
    try {
      const t = await api('/api/v1/auth/token', { method: 'POST',
        body: JSON.stringify({ email: $('email').value, password: $('password').value }) });
      token = t.accessToken;
      $('whoName').textContent = t.name; $('whoRole').textContent = t.role;
      $('login').hidden = true; $('app').hidden = false; $('who').hidden = false;
      $('password').value = '';
      load();
    } catch (err) { $('loginError').textContent = err.message; }
  });
  $('logout').addEventListener('click', signOut);
  $('refresh').addEventListener('click', () => load());

  async function load() {
    const d = await api('/api/v1/dashboard');
    const k = [
      ['Active patients', d.activePatients],
      ['Appointments today', Object.values(d.appointmentsToday).reduce((a, b) => a + b, 0)],
      ['Bed occupancy', d.beds.occupancyPercent + '%'],
      ['Lab orders open', d.labOrdersPending],
      ['Critical results unacknowledged', d.criticalResultsUnacknowledged, d.criticalResultsUnacknowledged > 0],
      ['NEWS2 high-risk (24h)', d.news2HighRiskLast24h, d.news2HighRiskLast24h > 0],
      ['Low-stock items', d.lowStockItems, d.lowStockItems > 0],
      ['My unread alerts', d.myUnreadAlerts, d.myUnreadAlerts > 0],
    ];
    if (d.billedToday != null) k.push(['Billed today', Number(d.billedToday).toLocaleString()]);
    $('kpis').innerHTML = k.map(([l, v, warn]) =>
      `<div class="kpi${warn ? ' warn' : ''}"><div class="v">${esc(v)}</div><div class="l">${esc(l)}</div></div>`).join('');

    $('occ').textContent = `${d.beds.occupied}/${d.beds.totalBeds} occupied`;
    const blood = d.bloodInventory || {};
    const groups = ['O-', 'O+', 'A-', 'A+', 'B-', 'B+', 'AB-', 'AB+'];
    $('blood').innerHTML = '<table><tr><th></th>' + groups.map((g) => `<th>${g}</th>`).join('') + '</tr>' +
      Object.keys(blood).map((c) => `<tr><th>${esc(c.replace('_', ' '))}</th>` +
        groups.map((g) => `<td>${esc(blood[c][g] ?? 0)}</td>`).join('') + '</tr>').join('') + '</table>';

    try {
      const beds = await api('/api/v1/wards/beds');
      $('beds').innerHTML = beds.map((b) =>
        `<div class="bed ${esc(b.status)}" title="${esc(b.ward)} ${esc(b.bedNumber)}: ${esc(b.status)}">${esc(b.bedNumber)}<small>${esc(b.ward)}</small></div>`).join('');
    } catch { $('beds').innerHTML = '<p class="muted">Your role cannot see the bed board.</p>'; }

    const alerts = await api('/api/v1/notifications');
    $('alerts').innerHTML = alerts.length ? alerts.map((a) =>
      `<li><div class="t">${esc(a.type.replaceAll('_', ' '))}</div>${esc(a.message)}</li>`).join('')
      : '<li class="muted">No unread alerts.</li>';
  }

  $('searchForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    try {
      const page = await api('/api/v1/patients?q=' + encodeURIComponent($('q').value));
      $('patients').innerHTML = page.content.length ? page.content.map((p) =>
        `<li><strong>${esc(p.name)}</strong> · ${esc(p.mrn)} · ${esc(p.age)} y · ${esc(p.gender)}</li>`).join('')
        : '<li class="muted">No match.</li>';
    } catch (err) { $('patients').innerHTML = `<li class="error">${esc(err.message)}</li>`; }
  });
})();
