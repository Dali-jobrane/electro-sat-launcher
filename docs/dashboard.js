'use strict';
// Sign-in without a server: login.json holds the owner's GitHub token encrypted with the user name and
// password, which never leave the browser. The file is public, so its safety rests on the password: keep
// the length rule and the slow key derivation. GitHub itself checks the token on every write.
if (window.top !== window.self) { document.documentElement.remove(); throw new Error('Framing is not allowed'); }

const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const API = 'https://api.github.com';
const VAULT = 'electro-sat-dashboard-vault';
const VAULT_ROUNDS = 600000;   // the first version of the dashboard kept the token on each device
const LOGIN_FILE = 'login.json';
const LOGIN_ROUNDS = 1000000;
const MIN_PASSWORD = 16;
const LOCK_AFTER = 15 * 60 * 1000;
const MAX_ITEMS = 10;
const COLORS = {gold: ['ذهبي', '#ffc45a'], red: ['أحمر', '#ff7a6b'], green: ['أخضر', '#6fdc97'], blue: ['أزرق', '#7dbbff']};
const SIZES = {small: [24, 13], medium: [32, 16], large: [42, 20]};
const SPEEDS = {slow: 45, normal: 70, fast: 110};
const FILES = {ads: 'announcements.json', apps: 'catalog.json'};

const $ = id => document.getElementById(id);
const encoder = new TextEncoder();
let token = null, page = 'ads', busy = false, lastUse = Date.now();
const docs = {ads: null, apps: null};   // each: {draft, saved, sha}
let account = null;    // the contents of login.json, or null when there is none yet
let renewal = null;    // the user name and password to keep when an expired token is replaced

/* ---------- helpers ---------- */
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}
function say(id, text, kind = '') { $(id).textContent = text; $(id).className = 'status ' + kind; }
const toBase64 = bytes => { let s = ''; for (const b of bytes) s += String.fromCharCode(b); return btoa(s); };
const fromBase64 = text => Uint8Array.from(atob(text.replace(/\s/g, '')), c => c.charCodeAt(0));
const pretty = data => JSON.stringify(data, null, 2) + '\n';

/* ---------- encrypted token ---------- */
async function deriveKey(password, salt, rounds) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(password.normalize('NFKC')), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({name: 'PBKDF2', hash: 'SHA-256', salt, iterations: rounds}, base, {name: 'AES-GCM', length: 256}, false, ['encrypt', 'decrypt']);
}
const userBytes = user => encoder.encode(user.normalize('NFKC').trim().toLowerCase());
async function sealToken(secret, user, password) {
  const salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await deriveKey(password, salt, LOGIN_ROUNDS);
  const data = await crypto.subtle.encrypt({name: 'AES-GCM', iv, additionalData: userBytes(user)}, key, encoder.encode(secret));
  return {version: 1, rounds: LOGIN_ROUNDS, salt: toBase64(salt), iv: toBase64(iv), data: toBase64(new Uint8Array(data))};
}
async function openToken(user, password) {
  const key = await deriveKey(password, fromBase64(account.salt), account.rounds);
  const plain = await crypto.subtle.decrypt({name: 'AES-GCM', iv: fromBase64(account.iv), additionalData: userBytes(user)}, key, fromBase64(account.data));
  return new TextDecoder().decode(plain);
}
async function saveAccount(user, password) {
  const box = await sealToken(token, user, password);
  let sha;
  try { sha = (await api(filePath(LOGIN_FILE) + '?ref=main')).sha; } catch (error) { if (error.status !== 404) throw error; }
  await api(filePath(LOGIN_FILE), {method: 'PUT', body: JSON.stringify({
    message: 'Update dashboard sign-in', branch: 'main', sha, content: toBase64(encoder.encode(pretty(box)))
  })});
  account = box;
  localStorage.removeItem(VAULT);
}
async function openVault(password) {
  const box = JSON.parse(localStorage.getItem(VAULT));
  const plain = await crypto.subtle.decrypt({name: 'AES-GCM', iv: fromBase64(box.iv)}, await deriveKey(password, fromBase64(box.salt), VAULT_ROUNDS), fromBase64(box.data));
  return new TextDecoder().decode(plain);
}

/* ---------- GitHub ---------- */
class ApiError extends Error { constructor(status) { super('HTTP ' + status); this.status = status; } }
async function api(path, options = {}, secret = token) {
  const response = await fetch(API + path, {
    ...options, cache: 'no-store', credentials: 'omit', redirect: 'error',
    headers: {Accept: 'application/vnd.github+json', ...(secret ? {Authorization: 'Bearer ' + secret} : {}), 'X-GitHub-Api-Version': '2022-11-28'}
  });
  if (!response.ok) throw new ApiError(response.status);
  return response.json();
}
// Read as a plain file: GitHub's API allows few requests from a network that has not signed in.
async function readAccount() {
  const response = await fetch(`https://raw.githubusercontent.com/${OWNER}/${REPO}/main/${LOGIN_FILE}?time=${Date.now()}`,
    {cache: 'no-store', credentials: 'omit', redirect: 'error'});
  if (!response.ok && response.status !== 404) throw new ApiError(response.status);
  account = response.ok ? await response.json() : null;
}
const filePath = name => `/repos/${OWNER}/${REPO}/contents/${name}`;
async function checkOwner(secret) {
  const user = await api('/user', {}, secret);
  if (String(user.login).toLowerCase() !== OWNER.toLowerCase()) throw new Error('owner');
}
function explain(error) {
  if (error.message === 'owner') return 'هذا الرمز ليس لحساب ' + OWNER + '.';
  if (error.status === 401) return 'انتهى الربط مع GitHub أو أُلغي. اربط اللوحة من جديد.';
  if (error.status === 403 || error.status === 404) return 'الربط مع GitHub لا يسمح بالكتابة على ' + REPO + '. راجع خطوتي المستودع والصلاحية.';
  if (error.status === 409 || error.status === 422) return 'تغيّر الملف في GitHub منذ فتحته. اضغط «تراجع» لتحميل آخر نسخة ثم أعد التعديل.';
  if (error.status) return 'رد GitHub بخطأ ' + error.status + '. حاول بعد قليل.';
  return 'تعذر الاتصال بـ GitHub. تحقق من الإنترنت ثم أعد المحاولة.';
}

/* ---------- data ---------- */
function readAds(raw) {
  const style = raw.style || {};
  const source = Array.isArray(raw.items) ? raw.items : raw.message ? [raw] : [];
  return {
    active: Array.isArray(raw.items) ? !!raw.active : !!raw.enabled,
    size: SIZES[style.size] ? style.size : 'small',
    speed: SPEEDS[style.speed] ? style.speed : 'normal',
    items: source.slice(0, MAX_ITEMS).map(item => ({
      enabled: !!item.enabled, label: String(item.label || ''), message: String(item.message || ''),
      color: COLORS[item.color] ? item.color : 'gold'
    }))
  };
}
function writeAds(draft) {
  const items = draft.items.map(item => ({
    enabled: item.enabled, label: item.label.trim() || 'OFFERS', message: item.message.replace(/\s+/g, ' ').trim(), color: item.color
  }));
  // The top three fields are all that launcher 1.1.0 reads, so it shows the first message only.
  const old = items.find(item => item.enabled && item.message);
  return {
    enabled: draft.active && !!old, label: old ? old.label : 'OFFERS', message: old ? old.message : '',
    version: 2, active: draft.active,
    style: {size: draft.size, speed: draft.speed}, items
  };
}
const APP_FIELDS = ['name', 'apkUrl', 'version', 'description', 'iconUrl'];
// A link copied from a file's page on GitHub opens a web page; the launcher needs the file itself.
const directLink = url => url.replace(/^https:\/\/github\.com\/([^/]+\/[^/]+)\/(?:blob|raw)\/(.+?)(?:\?.*)?$/, 'https://raw.githubusercontent.com/$1/$2');
const codecs = {
  ads: {read: readAds, write: writeAds, empty: {}},
  apps: {
    read: raw => (Array.isArray(raw.apps) ? raw.apps : []).map(a => Object.fromEntries(APP_FIELDS.map(key => [key, String(a[key] || '')]))),
    write: apps => ({apps: apps.map(a => {
      const out = Object.fromEntries(APP_FIELDS.map(key => [key, a[key].trim()]));
      out.apkUrl = directLink(out.apkUrl); out.iconUrl = directLink(out.iconUrl);
      return out;
    })}),
    empty: {apps: []}
  }
};
const dirty = key => !!docs[key] && pretty(codecs[key].write(docs[key].draft)) !== docs[key].saved;
async function load(key) {
  let raw = codecs[key].empty, sha;
  try {
    const file = await api(filePath(FILES[key]) + '?ref=main');
    sha = file.sha;
    raw = JSON.parse(new TextDecoder().decode(fromBase64(file.content)));
  } catch (error) { if (error.status !== 404) throw error; }
  const draft = codecs[key].read(raw);
  docs[key] = {draft, sha, saved: pretty(codecs[key].write(draft))};
}
function problem(key) {
  if (key === 'ads') {
    const {items, active} = docs.ads.draft;
    for (const [i, item] of items.entries()) {
      if (item.enabled && !item.message.trim()) return `اكتب نص الإعلان ${i + 1} أو عطّله.`;
    }
    if (active && !items.some(item => item.enabled)) return 'فعّل إعلانًا واحدًا على الأقل، أو أوقف الشريط.';
    return '';
  }
  const https = value => { try { return new URL(value).protocol === 'https:'; } catch (_) { return false; } };
  for (const [i, a] of docs.apps.draft.entries()) {
    if (!a.name.trim()) return `أدخل اسم التطبيق ${i + 1}.`;
    if (docs.apps.draft.findIndex(b => b.name.trim() === a.name.trim()) !== i) return `الاسم «${a.name.trim()}» مكرر.`;
    if (!https(a.apkUrl) || (a.iconUrl && !https(a.iconUrl))) return `روابط التطبيق ${i + 1} يجب أن تبدأ بـ https.`;
  }
  return '';
}

/* ---------- screens ---------- */
function showGate(message = '', kind = '', form = '') {
  $('app').hidden = true; $('gate').hidden = false;
  form = form || (account ? 'login' : localStorage.getItem(VAULT) ? 'unlock' : 'setup');
  for (const id of ['login', 'unlock', 'setup']) $(id).hidden = id !== form;
  $('relink').hidden = form === 'setup';
  $(form).querySelector('input').focus();
  say('gate-status', message, kind);
}
function lock(message = '') { token = null; showGate(message); }
function openPage(key) {
  page = key;
  document.querySelectorAll('[data-page]').forEach(b => { if (b.dataset.page === key) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  for (const name of ['ads', 'apps', 'account']) $(name).hidden = name !== key;
  $('footer').hidden = key === 'account';
  $('account-title').textContent = account ? 'تغيير اسم المستخدم وكلمة السر' : 'اختر اسم مستخدم وكلمة سر';
  refresh(); restartPreview();
}
async function enter(secret) {
  await checkOwner(secret);
  token = secret;
  try { for (const key of Object.keys(FILES)) if (!dirty(key)) await load(key); }
  catch (error) { token = null; throw error; }
  lastUse = Date.now();
  $('gate').hidden = true; $('app').hidden = false;
  render(); openPage(account ? page : 'account');
}
function refresh() {
  if (page === 'account') return;
  const changed = dirty(page);
  $('publish').disabled = busy || !changed;
  $('discard').disabled = busy;
  if (!busy) say('status', changed ? 'لديك تعديلات لم تُنشر.' : 'كل شيء منشور.');
}
function edited() { refresh(); restartPreview(); }
function render() { renderAds(); renderApps(); restartPreview(); }

function field(title, input, extra) { return el('label', {}, title, input, ...(extra ? [extra] : [])); }
function bind(input, target, key, after = () => {}) {
  input.value = target[key];
  input.addEventListener('input', () => { target[key] = input.value; after(); edited(); });
  return input;
}
function itemState(item) {
  if (!item.enabled) return ['معطّل', ''];
  if (!item.message.trim()) return ['بلا نص', 'error'];
  return docs.ads.draft.active ? ['يظهر الآن', 'live'] : ['جاهز، والشريط متوقف', ''];
}
function move(list, from, to, redraw) { list.splice(to, 0, list.splice(from, 1)[0]); redraw(); edited(); }
function renderAds() {
  const draft = docs.ads.draft, list = $('ad-list');
  $('active').checked = draft.active; $('size').value = draft.size; $('speed').value = draft.speed;
  $('add-ad').disabled = draft.items.length >= MAX_ITEMS;
  list.replaceChildren(...draft.items.map((item, i) => {
    const chip = el('span', {className: 'chip'});
    const mark = () => { const [text, kind] = itemState(item); chip.textContent = text; chip.className = 'chip ' + kind; };
    const on = el('input', {type: 'checkbox', checked: item.enabled});
    on.addEventListener('change', () => { item.enabled = on.checked; mark(); edited(); });
    const count = el('small', {className: 'count'});
    const tally = () => { count.textContent = `${item.message.length} / 500`; mark(); };
    const color = el('select', {}, ...Object.entries(COLORS).map(([value, [name]]) => el('option', {value, textContent: name})));
    const up = el('button', {type: 'button', textContent: '↑', ariaLabel: 'تقديم الإعلان', disabled: i === 0, onclick: () => move(draft.items, i, i - 1, renderAds)});
    const down = el('button', {type: 'button', textContent: '↓', ariaLabel: 'تأخير الإعلان', disabled: i === draft.items.length - 1, onclick: () => move(draft.items, i, i + 1, renderAds)});
    const remove = el('button', {type: 'button', className: 'danger', textContent: 'حذف', onclick: () => { draft.items.splice(i, 1); renderAds(); edited(); }});
    const message = bind(el('textarea', {rows: 2, maxLength: 500, dir: 'auto', placeholder: 'اكتب العرض أو الخبر هنا'}), item, 'message', tally);
    tally();
    return el('article', {className: 'panel'},
      el('div', {className: 'item-head'}, el('label', {}, on, `إعلان ${i + 1}`), chip, up, down, remove),
      field('النص', message, count),
      el('div', {className: 'fields'},
        field('العنوان', bind(el('input', {maxLength: 16, dir: 'auto', placeholder: 'OFFERS'}), item, 'label')),
        field('اللون', bind(color, item, 'color'))));
  }));
  if (!draft.items.length) list.append(el('p', {className: 'empty', textContent: 'لا توجد إعلانات. أضف أول إعلان.'}));
}
function renderApps() {
  const apps = docs.apps.draft, list = $('app-list');
  const text = (title, target, key, props = {}) => field(title, bind(el('input', props), target, key));
  list.replaceChildren(...apps.map((app, i) => el('article', {className: 'panel'},
    el('div', {className: 'item-head'}, el('b', {className: 'grow', textContent: `تطبيق ${i + 1}`}),
      el('button', {type: 'button', textContent: '↑', ariaLabel: 'تقديم التطبيق', disabled: i === 0, onclick: () => move(apps, i, i - 1, renderApps)}),
      el('button', {type: 'button', textContent: '↓', ariaLabel: 'تأخير التطبيق', disabled: i === apps.length - 1, onclick: () => move(apps, i, i + 1, renderApps)}),
      el('button', {type: 'button', className: 'danger', textContent: 'حذف', onclick: () => { apps.splice(i, 1); renderApps(); edited(); }})),
    text('الاسم', app, 'name', {maxLength: 80, dir: 'auto'}),
    text('رابط التنزيل', app, 'apkUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}),
    el('details', {open: !!(app.version || app.description || app.iconUrl)}, el('summary', {textContent: 'خيارات إضافية'}),
      el('div', {className: 'fields'},
        text('الإصدار: غيّره عند رفع نسخة أحدث ليظهر زر التحديث', app, 'version', {maxLength: 32, dir: 'ltr', placeholder: '1.0.0'}),
        text('وصف قصير', app, 'description', {maxLength: 160, dir: 'auto'}),
        text('رابط الأيقونة', app, 'iconUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}))))));
  if (!apps.length) list.append(el('p', {className: 'empty', textContent: 'لا توجد تطبيقات بعد.'}));
}

/* ---------- preview: same rules as AnnouncementBar.java ---------- */
let previewFrame = 0;
function restartPreview() {
  cancelAnimationFrame(previewFrame);
  if (!docs.ads || $('app').hidden || $('ads').hidden) return;
  const draft = docs.ads.draft, strip = $('strip');
  const live = draft.active ? draft.items.filter(item => itemState(item)[1] === 'live') : [];
  $('bar').hidden = !live.length; $('tv-empty').hidden = !!live.length;
  if (!live.length) return;
  const [height, size] = SIZES[draft.size];
  const rtlText = text => { const strong = text.match(/\p{L}/u); return !!strong && /[\u0590-\u08ff\ufb1d-\ufefc]/.test(strong[0]); };
  const rtl = rtlText(live[0].message);
  const segments = () => live.map(item => {
    const title = el('b', {textContent: item.label.trim() || 'OFFERS'});
    title.style.color = COLORS[item.color][1];
    const words = el('span', {dir: rtlText(item.message) ? 'rtl' : 'ltr'}, title, item.message.replace(/\s+/g, ' ').trim());
    return el('span', {className: 'segment'}, words, el('i'));
  });
  $('bar').style.height = height + 'px'; $('bar').style.fontSize = size + 'px';
  strip.style.transform = 'none';
  strip.dir = rtl ? 'rtl' : 'ltr';
  strip.replaceChildren(...segments());
  const width = strip.offsetWidth;
  for (let covered = width; covered < $('bar').clientWidth + width; covered += width) strip.append(...segments());
  let start = 0;
  const tick = now => {
    start = start || now;
    const moved = (now - start) / 1000 * SPEEDS[draft.speed] % width;
    strip.style.transform = `translateX(${rtl ? moved : -moved}px)`;
    previewFrame = requestAnimationFrame(tick);
  };
  previewFrame = requestAnimationFrame(tick);
}

/* ---------- actions ---------- */
async function working(form, task) {
  const controls = form.querySelectorAll('button,input');
  controls.forEach(c => { c.disabled = true; });
  say('gate-status', 'جارٍ التحقق…');
  try { await task(); say('gate-status', ''); form.reset(); }
  catch (error) { say('gate-status', error.name === 'OperationError' ? 'اسم المستخدم أو كلمة السر غير صحيحة.' : explain(error), 'bad'); }
  finally { controls.forEach(c => { c.disabled = false; }); }
}
$('login').addEventListener('submit', event => {
  event.preventDefault();
  const user = $('user').value, password = $('password').value;
  working($('login'), async () => {
    const secret = await openToken(user, password);
    try { await enter(secret); }
    catch (error) {
      if (error.status !== 401) throw error;
      renewal = {user, password};
      setTimeout(() => showGate('كلمة السر صحيحة، لكن الربط مع GitHub انتهى. اربطه مرة واحدة وستبقى كلمة السر نفسها.', 'bad', 'setup'));
    }
  });
});
$('unlock').addEventListener('submit', event => {
  event.preventDefault();
  working($('unlock'), async () => enter(await openVault($('pass').value)));
});
$('setup').addEventListener('submit', event => {
  event.preventDefault();
  const secret = $('token').value.trim();
  if (!secret.startsWith('github_pat_')) { say('gate-status', 'استخدم رمزًا من نوع Fine-grained يبدأ بـ github_pat_ لأنه محصور بمستودع واحد.', 'bad'); return; }
  working($('setup'), async () => {
    await enter(secret);
    const keep = renewal;
    renewal = null;
    if (!keep) { openPage('account'); return; }
    try { await saveAccount(keep.user, keep.password); }
    catch (error) { openPage('account'); say('account-status', explain(error), 'bad'); }
  });
});
$('relink').addEventListener('click', () => { renewal = null; showGate('اربط اللوحة من جديد ثم اختر كلمة سر جديدة.', '', 'setup'); });
$('suggest').addEventListener('click', () => {
  const letters = 'abcdefghjkmnpqrstuvwxyz23456789', pick = () => {   // no look-alikes such as l and 1
    for (;;) { const [n] = crypto.getRandomValues(new Uint8Array(1)); if (n < 248) return letters[n % 31]; }
  };
  const password = Array.from({length: 4}, () => Array.from({length: 5}, pick).join('')).join('-');
  for (const id of ['new-pass', 'new-again']) { $(id).type = 'text'; $(id).value = password; }
  say('account-status', 'احفظ كلمة السر هذه في مكان آمن قبل الضغط على «حفظ».');
});
$('account-form').addEventListener('submit', async event => {
  event.preventDefault();
  const user = $('new-user').value.trim(), password = $('new-pass').value;
  const issue = user.length < 3 ? 'اسم المستخدم قصير.'
    : password !== $('new-again').value ? 'كلمتا السر غير متطابقتين.'
    : [...password].length < MIN_PASSWORD ? `كلمة السر قصيرة: ${[...password].length} من ${MIN_PASSWORD} حرفًا.`
    : new Set(password).size < 8 || /^\d+$/.test(password) || password.toLowerCase().includes(user.toLowerCase()) ? 'كلمة السر سهلة التخمين. نوّع الأحرف ولا تضع فيها اسم المستخدم.' : '';
  if (issue) { say('account-status', issue, 'bad'); return; }
  const button = $('account-form').querySelector('[type=submit]');
  button.disabled = true; busy = true; say('account-status', 'جارٍ الحفظ…');
  try {
    await saveAccount(user, password);
    $('account-form').reset();
    for (const id of ['new-pass', 'new-again']) $(id).type = 'password';
    openPage('account');
    say('account-status', 'تم. تدخل بهما من أي جهاز، وقد تحتاج الأجهزة الأخرى إلى 5 دقائق.', 'good');
  } catch (error) { say('account-status', explain(error), 'bad'); }
  busy = false; button.disabled = false;
});
$('lock').addEventListener('click', () => lock());
$('publish').addEventListener('click', async () => {
  const key = page, issue = problem(key);
  if (issue) { say('status', issue, 'bad'); return; }
  const doc = docs[key], body = pretty(codecs[key].write(doc.draft));
  busy = true; refresh(); say('status', 'جارٍ النشر…');
  let result;
  try {
    const saved = await api(filePath(FILES[key]), {method: 'PUT', body: JSON.stringify({
      message: 'Update ' + FILES[key] + ' from dashboard', branch: 'main', sha: doc.sha, content: toBase64(encoder.encode(body))
    })});
    doc.sha = saved.content.sha; doc.saved = body;
    result = [key === 'ads' ? 'نُشر. يصل إلى الأجهزة خلال ثوانٍ، وإلى الإصدارات القديمة خلال دقائق.' : 'نُشر. تظهر في متجر اللانشر خلال ثوانٍ، وفي الإصدارات القديمة خلال دقائق.', 'good'];
  } catch (error) { result = [explain(error), 'bad']; }
  busy = false; refresh(); say('status', ...result);
});
$('discard').addEventListener('click', async () => {
  if (dirty(page) && !confirm('ستُحذف تعديلاتك غير المنشورة وتُحمّل آخر نسخة من GitHub. هل تتابع؟')) return;
  busy = true; refresh(); say('status', 'جارٍ التحميل…');
  let failure = '';
  try { await load(page); render(); } catch (error) { failure = explain(error); }
  busy = false; refresh(); if (failure) say('status', failure, 'bad');
});
$('active').addEventListener('change', event => { docs.ads.draft.active = event.target.checked; renderAds(); edited(); });
for (const key of ['size', 'speed']) $(key).addEventListener('change', event => { docs.ads.draft[key] = event.target.value; edited(); });
$('add-ad').addEventListener('click', () => {
  docs.ads.draft.items.push({enabled: true, label: 'OFFERS', message: '', color: 'gold'});
  renderAds(); edited(); $('ad-list').lastElementChild.querySelector('textarea').focus();
});
$('add-app').addEventListener('click', () => {
  docs.apps.draft.push(Object.fromEntries(APP_FIELDS.map(key => [key, ''])));
  renderApps(); edited(); $('app-list').lastElementChild.querySelector('input').focus();
});
document.querySelectorAll('[data-page]').forEach(button => button.addEventListener('click', () => openPage(button.dataset.page)));
for (const type of ['pointerdown', 'keydown']) document.addEventListener(type, () => { lastUse = Date.now(); }, true);
setInterval(() => {
  if (token && !busy && Date.now() - lastUse > LOCK_AFTER) lock('قُفلت اللوحة لعدم الاستخدام. تعديلاتك ما زالت هنا.');
}, 10000);
window.addEventListener('beforeunload', event => { if (dirty('ads') || dirty('apps')) event.preventDefault(); });

$('token-link').href = 'https://github.com/settings/personal-access-tokens/new?' + new URLSearchParams({
  name: 'Electro-Sat Dashboard', description: 'Edit announcements and apps for ' + REPO, target_name: OWNER, expires_in: '366', contents: 'write'
});
readAccount().then(() => showGate(), () => showGate('تعذر الاتصال بـ GitHub. تحقق من الإنترنت ثم أعد تحميل الصفحة.', 'bad', 'login'));
