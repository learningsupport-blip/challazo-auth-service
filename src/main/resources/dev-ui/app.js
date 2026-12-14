// Test UI for challazo-auth-service. Local profile only. Plain JS, no build step.
// The access token lives only in memory; the refresh token is the httpOnly cookie the API sets.
'use strict';

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

const state = {
  token: null,       // access token (memory only)
  user: null,        // { user_id, email, name, role, profile_completed }
  signupSession: null,
  signupEmail: null,
  me: null,
};

// ---------- API ----------

let refreshing = null;

/** Calls the API, logs the response, and on 401 INVALID_TOKEN refreshes once and retries. */
async function api(method, path, body, { auth = true, retry = true } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth && state.token) headers.Authorization = 'Bearer ' + state.token;
  let res;
  try {
    res = await fetch(path, {
      method, headers, credentials: 'same-origin',
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (e) {
    log(method, path, 0, { error: String(e) });
    return { ok: false, status: 0, data: { detail: { code: 'NETWORK_ERROR', message: 'Could not reach the API' } } };
  }
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  log(method, path, res.status, data);

  if (res.status === 401 && retry && auth && state.token && data?.detail?.code === 'INVALID_TOKEN') {
    if (await refreshToken()) return api(method, path, body, { auth, retry: false });
  }
  return { ok: res.ok, status: res.status, data };
}

/** POST /auth/refresh with the cookie. One call at a time. Returns true when a new token came back. */
function refreshToken() {
  if (!refreshing) {
    refreshing = api('POST', '/auth/refresh', undefined, { auth: false, retry: false })
      .then(r => {
        if (r.ok) { setSession(r.data); return true; }
        clearSession();
        return false;
      })
      .finally(() => { refreshing = null; });
  }
  return refreshing;
}

function setSession(body) {
  state.token = body.access_token;
  state.user = {
    user_id: body.user_id ?? body.id ?? state.user?.user_id,
    email: body.email ?? state.user?.email,
    name: body.name ?? state.user?.name,
    role: body.role ?? state.user?.role,
    profile_completed: body.profile_completed ?? state.user?.profile_completed,
  };
  renderNav();
}

function clearSession() {
  state.token = null;
  state.user = null;
  state.me = null;
  renderNav();
}

// ---------- Response log ----------

function log(method, path, status, data) {
  const body = $('#log-body');
  $$('details', body).forEach(d => { d.open = false; });
  const item = document.createElement('details');
  item.open = true;
  const cls = status >= 500 || status === 0 ? 's5' : status >= 400 ? 's4' : 's2';
  const time = new Date().toLocaleTimeString();
  item.innerHTML = `<summary><span class="${cls}">${status || 'ERR'}</span> ${method} ${escapeHtml(path)} <span style="color:#8b949e">${time}</span></summary><pre></pre>`;
  $('pre', item).textContent = typeof data === 'string' ? data : JSON.stringify(data, null, 2);
  body.prepend(item);
  while (body.children.length > 40) body.lastChild.remove();
}

$('#log-toggle').onclick = () => $('#log').classList.toggle('collapsed');
$('#log-clear').onclick = () => { $('#log-body').innerHTML = ''; };

// ---------- Errors under fields ----------

// Error codes that belong to one field (the API names other fields in VALIDATION_ERROR messages).
const CODE_FIELD = {
  EMAIL_TAKEN: 'email', EMAIL_MISMATCH: 'email', ALREADY_VERIFIED: 'email', RATE_LIMITED: 'email',
  RESEND_COOLDOWN: 'email', EMAIL_SEND_FAILED: 'email', INVALID_CREDENTIALS: 'password',
  NO_CODE: 'code', EXPIRED: 'code', INVALID_CODE: 'code', TOO_MANY_ATTEMPTS: 'code',
  PRODUCT_ID_REQUIRED: 'product_id', PRODUCT_NOT_SELECTABLE: 'product_id', PRODUCT_INACTIVE: 'product_id',
  MOBILE_TAKEN: 'mobile_number', PHONE_TAKEN: 'mobile_number',
  CAMPUS_REQUIRED: 'university_id', CAMPUS_NOT_NIAT: 'university_id', UNKNOWN_UNIVERSITY: 'university_id',
  BATCH_REQUIRED: 'batch_id', UNKNOWN_BATCH: 'batch_id', NIAT_ID_REQUIRED: 'niat_id', NIAT_ID_TAKEN: 'niat_id',
  CURRENT_PASSWORD_REQUIRED: 'current_password', CURRENT_PASSWORD_INCORRECT: 'current_password',
  UNIVERSITY_EXISTS: 'name', BATCH_EXISTS: 'name',
};

function clearErrors(root) {
  $$('.err', root).forEach(e => { e.textContent = ''; });
}

function fieldError(root, field, message) {
  let el = $(`[data-err="${field}"]`, root);
  // "passwords_match: ..." and similar checks go under the confirm field.
  if (!el && /match/.test(field)) el = $('[data-err^="confirm"]', root);
  if (!el) return false;
  el.textContent = el.textContent ? el.textContent + '; ' + message : message;
  return true;
}

/** Puts the API error under the right fields of root, or at the bottom of the form. */
function showErrors(root, data, form = root) {
  const detail = data?.detail;
  const formErr = $('.form-err', form) || $('.form-err', root);
  if (!detail) { if (formErr) formErr.textContent = 'Request failed'; return; }
  const { code, message } = detail;
  let placed = false;
  if (code === 'VALIDATION_ERROR') {
    const rest = [];
    for (const part of String(message).split('; ')) {
      const i = part.indexOf(': ');
      if (i > 0 && fieldError(root, part.slice(0, i), part.slice(i + 2))) placed = true;
      else rest.push(part);
    }
    if (rest.length && formErr) formErr.textContent = rest.join('; ');
    return;
  }
  if (CODE_FIELD[code]) placed = fieldError(root, CODE_FIELD[code], message);
  if (!placed && formErr) formErr.textContent = `${message} (${code})`;
}

function formData(form) {
  return Object.fromEntries(new FormData(form).entries());
}

/** Disables the submit button while the handler runs. */
function onSubmit(form, handler) {
  form.addEventListener('submit', async e => {
    e.preventDefault();
    const btn = $('button[type=submit]', form);
    if (btn) btn.disabled = true;
    try { await handler(e); } finally { if (btn) btn.disabled = false; }
  });
}

// ---------- Navigation ----------

const isAdmin = () => ['super_admin', 'admin'].includes(state.user?.role);

function renderNav() {
  const signedIn = !!state.token;
  const visible = {
    signup: !signedIn,
    login: !signedIn,
    profile: signedIn && state.user?.profile_completed === false,
    account: signedIn,
    admin: signedIn && isAdmin() && state.user?.profile_completed !== false,
  };
  $$('#tabs button').forEach(b => { b.hidden = !visible[b.dataset.tab]; });
  $('#who').textContent = signedIn ? `${state.user.email} · ${state.user.role}` : 'Not signed in';
  const current = $('#tabs button.active')?.dataset.tab;
  if (!current || !visible[current]) show(signedIn ? (visible.profile ? 'profile' : 'account') : 'login');
}

function show(tab) {
  $$('#tabs button').forEach(b => b.classList.toggle('active', b.dataset.tab === tab));
  $$('main > section').forEach(s => { s.hidden = s.id !== tab; });
  if (tab === 'account') loadMe();
  if (tab === 'profile') loadProfileForm();
  if (tab === 'admin') loadAdmin();
}

$$('#tabs button').forEach(b => { b.onclick = () => show(b.dataset.tab); });

/** After login, sign-up or a completed profile. renderNav moves on to profile or account. */
function afterSignIn(body) {
  $('#login-msg').textContent = '';
  setSession(body);
}

// ---------- 1. Sign up ----------

const signupSection = $('#signup');
const startForm = $('#signup-start');
const verifyForm = $('#signup-verify');
const completeForm = $('#signup-complete');

async function sendOtp() {
  const r = await api('POST', '/auth/email/send-otp',
    { session_id: state.signupSession, email: state.signupEmail }, { auth: false });
  if (!r.ok) { showErrors(signupSection, r.data, verifyForm.hidden ? startForm : verifyForm); return false; }
  return true;
}

onSubmit(startForm, async () => {
  clearErrors(signupSection);
  const { first_name, last_name, email } = formData(startForm);
  let missing = false;
  if (!first_name.trim()) { fieldError(signupSection, 'first_name', 'First name is required'); missing = true; }
  if (!last_name.trim()) { fieldError(signupSection, 'last_name', 'Last name is required'); missing = true; }
  if (missing) return;
  const body = { email, role: 'student' };
  if (state.signupSession) body.session_id = state.signupSession; // changing the email keeps the session
  const r = await api('POST', '/auth/register/start', body, { auth: false });
  if (!r.ok) { showErrors(signupSection, r.data, startForm); return; }
  state.signupSession = r.data.session_id;
  state.signupEmail = email.trim();
  if (await sendOtp()) {
    $('#signup-email').textContent = state.signupEmail;
    verifyForm.hidden = false;
    completeForm.hidden = true;
    $('input[name=code]', verifyForm).focus();
  }
});

$('#resend').onclick = async () => {
  clearErrors(signupSection);
  if (await sendOtp()) $('.form-err', verifyForm).textContent = '';
};

onSubmit(verifyForm, async () => {
  clearErrors(signupSection);
  const r = await api('POST', '/auth/email/verify-otp',
    { session_id: state.signupSession, code: formData(verifyForm).code.trim() }, { auth: false });
  if (!r.ok) { showErrors(signupSection, r.data, verifyForm); return; }
  verifyForm.hidden = true;
  completeForm.hidden = false;
});

let productsLoaded = false;
$$('input[name=is_nxtwave_student]', completeForm).forEach(radio => {
  radio.onchange = async () => {
    const yes = formData(completeForm).is_nxtwave_student === 'true';
    $('#product-field').hidden = !yes;
    if (yes && !productsLoaded) {
      const r = await api('GET', '/products', undefined, { auth: false });
      if (r.ok) {
        fillSelect($('select[name=product_id]', completeForm), r.data, p => p.id, p => p.name, 'Select a product');
        productsLoaded = true;
      }
    }
  };
});

onSubmit(completeForm, async () => {
  clearErrors(signupSection);
  const start = formData(startForm);
  const f = formData(completeForm);
  const yes = f.is_nxtwave_student === 'true';
  const body = {
    session_id: state.signupSession,
    first_name: start.first_name,
    last_name: start.last_name,
    email: state.signupEmail,
    is_nxtwave_student: yes,
    password: f.password,
    confirm_password: f.confirm_password,
  };
  if (yes && f.product_id) body.product_id = f.product_id;
  const r = await api('POST', '/auth/register/complete', body, { auth: false });
  if (!r.ok) { showErrors(signupSection, r.data, completeForm); return; }
  [startForm, verifyForm, completeForm].forEach(f => f.reset());
  verifyForm.hidden = completeForm.hidden = true;
  $('#product-field').hidden = true;
  state.signupSession = state.signupEmail = null;
  afterSignIn(r.data);
});

// ---------- 2. Log in ----------

const loginForm = $('#login-form');
onSubmit(loginForm, async () => {
  clearErrors(loginForm);
  const r = await api('POST', '/auth/login', formData(loginForm), { auth: false });
  if (!r.ok) { showErrors(loginForm, r.data); return; }
  loginForm.reset();
  afterSignIn(r.data);
});

// ---------- 3. Complete profile ----------

const profileForm = $('#profile-form');
const campusSelect = $('select[name=university_id]', profileForm);
const batchSelect = $('select[name=batch_id]', profileForm);

async function loadProfileForm() {
  clearErrors(profileForm);
  const hint = $('#profile-hint');
  const r = await api('GET', '/auth/me');
  if (!r.ok) { showErrors(profileForm, r.data); return; }
  state.me = r.data;
  if (r.data.role !== 'student') {
    hint.textContent = 'This screen is for students. Staff complete their profile at /auth/profile/start and /auth/profile/complete (use Postman).';
    profileForm.hidden = true;
    return;
  }
  profileForm.hidden = false;
  const niat = r.data.product_category === 'NIAT';
  hint.textContent = niat
    ? `Product: ${r.data.product_name}. NIAT students add mobile, campus, batch and NIAT ID.`
    : `Product: ${r.data.product_name ?? 'none'}. Add your mobile number.`;
  $('#niat-fields').hidden = !niat;
  if (niat) {
    const u = await api('GET', '/universities', undefined, { auth: false });
    if (u.ok) {
      const campuses = u.data.filter(c => c.college_type === 'NIAT');
      fillSelect(campusSelect, campuses, c => c.id, c => c.display_label, 'Select a campus');
      resetBatches('Pick a campus first');
    }
  }
}

function resetBatches(label) {
  fillSelect(batchSelect, [], null, null, label);
  batchSelect.disabled = true;
}

campusSelect.onchange = async () => {
  if (!campusSelect.value) { resetBatches('Pick a campus first'); return; }
  resetBatches('Loading...');
  const r = await api('GET', `/universities/${campusSelect.value}/batches`, undefined, { auth: false });
  if (!r.ok) { resetBatches('Could not load batches'); return; }
  fillSelect(batchSelect, r.data, b => b.id, b => b.name, r.data.length ? 'Select a batch' : 'No batches yet');
  batchSelect.disabled = r.data.length === 0;
};

onSubmit(profileForm, async () => {
  clearErrors(profileForm);
  const f = formData(profileForm);
  const start = await api('POST', '/auth/student-profile/start', { mobile_number: f.mobile_number });
  if (!start.ok) { showErrors(profileForm, start.data); return; }
  const body = { session_id: start.data.session_id, mobile_number: f.mobile_number };
  if (start.data.product_category === 'NIAT') {
    if (f.university_id) body.university_id = f.university_id;
    if (f.batch_id) body.batch_id = f.batch_id;
    if (f.niat_id) body.niat_id = f.niat_id;
  }
  const r = await api('POST', '/auth/student-profile/complete', body);
  if (!r.ok) { showErrors(profileForm, r.data); return; }
  profileForm.reset();
  afterSignIn(r.data);
});

// ---------- 4. My account ----------

async function loadMe() {
  const r = await api('GET', '/auth/me');
  const dl = $('#me');
  if (!r.ok) { dl.innerHTML = '<dt>Error</dt><dd></dd>'; $('dd', dl).textContent = r.data?.detail?.message ?? 'Failed'; return; }
  state.me = r.data;
  const m = r.data;
  const rows = [
    ['Name', m.name], ['Email', m.email], ['Role', m.role], ['Product', m.product_name],
    ['Campus', m.university ? `${m.university}${m.university_location ? ', ' + m.university_location : ''}` : null],
    ['Batch', m.batch_name], ['NIAT ID', m.niat_id], ['Mobile', m.mobile_no],
    ['Profile', m.profile_completed ? 'Completed' : 'Not completed'],
  ];
  dl.innerHTML = '';
  for (const [k, v] of rows) {
    const dt = document.createElement('dt'); dt.textContent = k;
    const dd = document.createElement('dd'); dd.textContent = v ?? '-';
    dl.append(dt, dd);
  }
}

$('#reload-me').onclick = loadMe;
$('#do-refresh').onclick = async () => { if (await refreshToken()) loadMe(); };
$('#show-password').onclick = () => { $('#password-form').hidden = !$('#password-form').hidden; };
$('#do-logout').onclick = async () => {
  await api('POST', '/auth/logout', undefined, { auth: false });
  clearSession();
};

const passwordForm = $('#password-form');
onSubmit(passwordForm, async () => {
  clearErrors(passwordForm);
  const r = await api('POST', '/auth/change-password', formData(passwordForm));
  if (!r.ok) { showErrors(passwordForm, r.data); return; }
  passwordForm.reset();
  passwordForm.hidden = true;
  clearSession(); // the API signs out every device; log in again with the new password
  $('#login-msg').textContent = r.data.message;
});

// ---------- 5. Admin ----------

const usersForm = $('#users-form');
const campusForm = $('#campus-form');
const batchForm = $('#batch-form');
let adminLoaded = false;
let usersRequest = 0; // only the newest users call fills the table

async function loadAdmin() {
  if (!adminLoaded) {
    // Every product (GENERAL too) needs product_management; fall back to the public list.
    let r = await api('GET', '/products/admin');
    if (!r.ok) r = await api('GET', '/products', undefined, { auth: false });
    if (r.ok) fillSelect($('select[name=product_id]', usersForm), r.data, p => p.id, p => p.name, 'All products');
    adminLoaded = true;
  }
  loadCampusesForBatch();
  loadUsers();
}

async function loadUsers() {
  const err = $('#users-err');
  err.textContent = '';
  // Filters apply only to the paged form of /admin/users (without page it returns everyone).
  const productId = formData(usersForm).product_id;
  const query = new URLSearchParams({ page: '1', page_size: '100' });
  if (productId) query.set('product_id', productId);
  const mine = ++usersRequest;
  const r = await api('GET', '/admin/users?' + query);
  if (mine !== usersRequest) return;
  const tbody = $('#users tbody');
  tbody.innerHTML = '';
  if (!r.ok) { $('#users-count').textContent = ''; err.textContent = `${r.data?.detail?.message} (${r.data?.detail?.code})`; return; }
  const items = r.data.items;
  $('#users-count').textContent = `Showing ${items.length} of ${r.data.total}`;
  if (!items.length) { tbody.innerHTML = '<tr><td colspan="7">No users</td></tr>'; return; }
  for (const u of items) {
    const tr = document.createElement('tr');
    for (const v of [u.name, u.email, u.role, u.product_name, u.university, u.batch_name,
      u.profile_completed ? 'done' : 'pending']) {
      const td = document.createElement('td'); td.textContent = v ?? '-'; tr.append(td);
    }
    tbody.append(tr);
  }
}

onSubmit(usersForm, loadUsers);

async function loadCampusesForBatch() {
  const r = await api('GET', '/universities', undefined, { auth: false });
  if (r.ok) fillSelect($('select[name=university_id]', batchForm), r.data, c => c.id,
    c => `${c.display_label} (${c.college_type})`, 'Select a campus');
}

onSubmit(campusForm, async () => {
  clearErrors(campusForm);
  const r = await api('POST', '/universities', formData(campusForm));
  if (!r.ok) { showErrors(campusForm, r.data); return; }
  campusForm.reset();
  $('.form-err', campusForm).textContent = '';
  await loadCampusesForBatch();
  $('select[name=university_id]', batchForm).value = r.data.id;
});

onSubmit(batchForm, async () => {
  clearErrors(batchForm);
  const f = formData(batchForm);
  if (!f.university_id) { fieldError(batchForm, 'university_id', 'Pick a campus'); return; }
  const r = await api('POST', `/universities/${f.university_id}/batches`,
    { name: f.name, total_students: f.total_students === '' ? null : Number(f.total_students) });
  if (!r.ok) { showErrors(batchForm, r.data); return; }
  $('input[name=name]', batchForm).value = '';
});

// ---------- Helpers ----------

function fillSelect(select, items, value, label, placeholder) {
  select.innerHTML = '';
  const first = document.createElement('option');
  first.value = '';
  first.textContent = placeholder;
  select.append(first);
  for (const item of items) {
    const o = document.createElement('option');
    o.value = value(item);
    o.textContent = label(item);
    select.append(o);
  }
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

// ---------- Start ----------

// A page reload loses the access token; the refresh cookie (if any) signs back in.
renderNav();
refreshToken();
