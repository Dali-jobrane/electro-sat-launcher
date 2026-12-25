'use strict';
// The page itself is public and holds no secrets. Every write goes to GitHub with the owner's own
// token, and GitHub rejects it unless that token may write to this repository.
if (window.top !== window.self) { document.documentElement.remove(); throw new Error('Framing is not allowed'); }

const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const API = 'https://api.github.com';
const VAULT = 'electro-sat-dashboard-vault';
const KDF_ROUNDS = 600000;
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

/* ---------- helpers ---------- */
function el(tag, props = {}, ...children) {
  const {data, ...rest} = props;
  const node = Object.assign(document.createElement(tag), rest);
  if (data) Object.assign(node.dataset, data);
  node.append(...children);
  return node;
}
function say(id, text, kind = '') { $(id).textContent = text; $(id).className = 'status ' + kind; }
const toBase64 = bytes => { let s = ''; for (const b of bytes) s += String.fromCharCode(b); return btoa(s); };
const fromBase64 = text => Uint8Array.from(atob(text.replace(/\s/g, '')), c => c.charCodeAt(0));
const pretty = data => JSON.stringify(data, null, 2) + '\n';

/* ---------- encrypted token ---------- */
async function deriveKey(password, salt) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(password), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({name: 'PBKDF2', hash: 'SHA-256', salt, iterations: KDF_ROUNDS}, base, {name: 'AES-GCM', length: 256}, false, ['encrypt', 'decrypt']);
}
async function saveVault(secret, password) {
  const salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12));
  const data = await crypto.subtle.encrypt({name: 'AES-GCM', iv}, await deriveKey(password, salt), encoder.encode(secret));
  localStorage.setItem(VAULT, JSON.stringify({salt: toBase64(salt), iv: toBase64(iv), data: toBase64(new Uint8Array(data))}));
}
async function openVault(password) {
  const box = JSON.parse(localStorage.getItem(VAULT));
  const plain = await crypto.subtle.decrypt({name: 'AES-GCM', iv: fromBase64(box.iv)}, await deriveKey(password, fromBase64(box.salt)), fromBase64(box.data));
  return new TextDecoder().decode(plain);
}

/* ---------- GitHub ---------- */
class ApiError extends Error { constructor(status) { super('HTTP ' + status); this.status = status; } }
async function api(path, options = {}, secret = token) {
  const response = await fetch(API + path, {
    ...options, cache: 'no-store', credentials: 'omit', redirect: 'error',
    headers: {Accept: 'application/vnd.github+json', Authorization: 'Bearer ' + secret, 'X-GitHub-Api-Version': '2022-11-28'}
  });
  if (!response.ok) throw new ApiError(response.status);
  return response.json();
}
const filePath = name => `/repos/${OWNER}/${REPO}/contents/${name}`;
async function checkOwner(secret) {
  const user = await api('/user', {}, secret);
  if (String(user.login).toLowerCase() !== OWNER.toLowerCase()) throw new Error('owner');
}
function explain(error) {
  if (error.message === 'owner') return 'هذا المفتاح ليس لحساب ' + OWNER + '.';
  if (error.status === 401) return 'المفتاح غير صالح أو انتهت مدته. أنشئ مفتاحًا جديدًا واربطه.';
  if (error.status === 403 || error.status === 404) return 'المفتاح لا يملك صلاحية الكتابة على ' + REPO + '. راجع خطوتي المستودع والصلاحية.';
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
    hold: Math.min(60, Math.max(4, parseInt(style.holdSeconds, 10) || 10)),
    items: source.slice(0, MAX_ITEMS).map(item => ({
      enabled: !!item.enabled, label: String(item.label || ''), message: String(item.message || ''),
      color: COLORS[item.color] ? item.color : 'gold', start: item.start || '', end: item.end || ''
    }))
  };
}
function writeAds(draft) {
  const items = draft.items.map(item => {
    const out = {enabled: item.enabled, label: item.label.trim() || 'OFFERS', message: item.message.replace(/\s+/g, ' ').trim(), color: item.color};
    if (item.start) out.start = item.start;
    if (item.end) out.end = item.end;
    return out;
  });
  // The top three fields are all that launcher 1.1.0 reads. It has no schedule, so it gets an undated item.
  const old = items.find(item => item.enabled && item.message && !item.start && !item.end);
  return {
    enabled: draft.active && !!old, label: old ? old.label : 'OFFERS', message: old ? old.message : '',
    version: 2, active: draft.active,
    style: {size: draft.size, speed: draft.speed, holdSeconds: draft.hold}, items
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
      if (item.start && item.end && item.start >= item.end) return `نهاية الإعلان ${i + 1} يجب أن تكون بعد بدايته.`;
    }
    if (active && !items.some(item => item.enabled)) return 'فعّل إعلانًا واحدًا على الأقل، أو أخفِ الشريط.';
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
function showGate(message = '', kind = '') {
  $('app').hidden = true; $('gate').hidden = false;
  const known = !!localStorage.getItem(VAULT);
  $('unlock').hidden = !known; $('setup').hidden = known;
  $(known ? 'pass' : 'token').focus();
  say('gate-status', message, kind);
}
function lock(message = '') { token = null; showGate(message); }
async function enter(secret) {
  await checkOwner(secret);
  token = secret;
  try { for (const key of Object.keys(FILES)) if (!dirty(key)) await load(key); }
  catch (error) { token = null; throw error; }
  lastUse = Date.now();
  $('gate').hidden = true; $('app').hidden = false;
  render(); refresh();
}
function refresh() {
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
function bindTime(target, key, after) {
  const input = el('input', {type: 'datetime-local'});
  const at = new Date(target[key]);
  if (target[key] && !isNaN(at)) input.value = new Date(at - at.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  input.addEventListener('input', () => { target[key] = input.value ? new Date(input.value).toISOString().replace('.000', '') : ''; after(); edited(); });
  return input;
}
function itemState(item) {
  const now = Date.now();
  if (!item.enabled) return ['معطّل', ''];
  if (!item.message.trim()) return ['بلا نص', 'error'];
  if (item.end && Date.parse(item.end) <= now) return ['انتهى', ''];
  if (item.start && Date.parse(item.start) > now) return ['مجدول', ''];
  return docs.ads.draft.active ? ['يظهر الآن', 'live'] : ['جاهز، والشريط مخفي', ''];
}
function move(list, from, to, redraw) { list.splice(to, 0, list.splice(from, 1)[0]); redraw(); edited(); }
function renderAds() {
  const draft = docs.ads.draft, list = $('ad-list');
  $('active').checked = draft.active; $('size').value = draft.size; $('speed').value = draft.speed; $('hold').value = draft.hold;
  $('add-ad').disabled = draft.items.length >= MAX_ITEMS;
  list.replaceChildren(...draft.items.map((item, i) => {
    const chip = el('span', {className: 'chip', data: {ad: i}});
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
        field('اللون', bind(color, item, 'color')),
        field('يبدأ (اختياري)', bindTime(item, 'start', mark)),
        field('ينتهي (اختياري)', bindTime(item, 'end', mark))));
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
    text('رابط تنزيل APK', app, 'apkUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}),
    el('details', {open: !!(app.version || app.description || app.iconUrl)}, el('summary', {textContent: 'خيارات إضافية'}),
      el('div', {className: 'fields'},
        text('الإصدار: غيّره عند رفع نسخة أحدث ليظهر زر التحديث', app, 'version', {maxLength: 32, dir: 'ltr', placeholder: '1.0.0'}),
        text('وصف قصير', app, 'description', {maxLength: 160, dir: 'auto'}),
        text('رابط الأيقونة', app, 'iconUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}))))));
  if (!apps.length) list.append(el('p', {className: 'empty', textContent: 'لا توجد تطبيقات بعد.'}));
}

/* ---------- preview: same rules as AnnouncementBar.java ---------- */
const preview = {timer: 0, frame: 0, index: -1};
function restartPreview() {
  clearTimeout(preview.timer); cancelAnimationFrame(preview.frame);
  preview.index = -1; stepPreview();
}
function stepPreview() {
  if (!docs.ads || $('app').hidden || $('ads').hidden) return;
  const draft = docs.ads.draft;
  const live = draft.active ? draft.items.filter(item => itemState(item)[1] === 'live') : [];
  $('bar').hidden = !live.length; $('tv-empty').hidden = !!live.length;
  if (!live.length) return;
  preview.index = (preview.index + 1) % live.length;
  const item = live[preview.index], label = $('bar-label'), text = $('bar-text');
  const [height, size] = SIZES[draft.size], tint = COLORS[item.color][1];
  const strong = item.message.match(/\p{L}/u);
  const rtl = !!strong && /[\u0590-\u08ff\ufb1d-\ufefc]/.test(strong[0]);
  $('bar').style.height = height + 'px'; $('bar').style.direction = rtl ? 'rtl' : 'ltr';
  label.textContent = item.label.trim() || 'OFFERS'; label.style.color = tint; label.style.background = tint + '26'; label.style.fontSize = size - 2 + 'px';
  text.textContent = item.message.replace(/\s+/g, ' ').trim(); text.style.fontSize = size + 'px'; text.style.direction = rtl ? 'rtl' : 'ltr';
  const room = $('bar-track').clientWidth, width = text.offsetWidth;
  const place = x => { text.style.transform = `translateX(${x}px)`; };
  if (width <= room) {
    place(rtl ? room - width : 0);
    if (live.length > 1) preview.timer = setTimeout(stepPreview, draft.hold * 1000);
    return;
  }
  const from = rtl ? -width : room, distance = room + width;
  let start = 0;
  const tick = now => {
    start = start || now;
    const moved = (now - start) / 1000 * SPEEDS[draft.speed];
    if (moved >= distance) { stepPreview(); return; }
    place(from + (rtl ? moved : -moved));
    preview.frame = requestAnimationFrame(tick);
  };
  place(from);
  preview.frame = requestAnimationFrame(tick);
}

/* ---------- actions ---------- */
async function working(form, task) {
  const controls = form.querySelectorAll('button,input');
  controls.forEach(c => { c.disabled = true; });
  say('gate-status', 'جارٍ التحقق…');
  try { await task(); say('gate-status', ''); form.reset(); }
  catch (error) { say('gate-status', error.name === 'OperationError' ? 'كلمة السر غير صحيحة.' : explain(error), 'bad'); }
  finally { controls.forEach(c => { c.disabled = false; }); }
}
$('setup').addEventListener('submit', event => {
  event.preventDefault();
  const secret = $('token').value.trim(), password = $('pass-new').value;
  if (!secret.startsWith('github_pat_')) { say('gate-status', 'استخدم مفتاحًا من نوع Fine-grained يبدأ بـ github_pat_ لأنه محصور بمستودع واحد.', 'bad'); return; }
  if (password !== $('pass-again').value) { say('gate-status', 'كلمتا السر غير متطابقتين.', 'bad'); return; }
  working($('setup'), async () => { await enter(secret); await saveVault(secret, password); });
});
$('unlock').addEventListener('submit', event => {
  event.preventDefault();
  working($('unlock'), async () => enter(await openVault($('pass').value)));
});
$('forget').addEventListener('click', () => {
  if (!confirm('سيُحذف المفتاح المحفوظ من هذا الجهاز. هل تتابع؟')) return;
  localStorage.removeItem(VAULT); showGate('احذف المفتاح القديم من إعدادات GitHub أيضًا.');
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
    result = [key === 'ads' ? 'نُشر. يصل إلى الأجهزة خلال دقائق.' : 'نُشر. تظهر التطبيقات في متجر اللانشر خلال دقائق.', 'good'];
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
$('hold').addEventListener('change', event => {
  const value = Math.min(60, Math.max(4, parseInt(event.target.value, 10) || 10));
  event.target.value = value; docs.ads.draft.hold = value; edited();
});
$('add-ad').addEventListener('click', () => {
  docs.ads.draft.items.push({enabled: true, label: 'OFFERS', message: '', color: 'gold', start: '', end: ''});
  renderAds(); edited(); $('ad-list').lastElementChild.querySelector('textarea').focus();
});
$('add-app').addEventListener('click', () => {
  docs.apps.draft.push(Object.fromEntries(APP_FIELDS.map(key => [key, ''])));
  renderApps(); edited(); $('app-list').lastElementChild.querySelector('input').focus();
});
document.querySelectorAll('[data-page]').forEach(button => button.addEventListener('click', () => {
  page = button.dataset.page;
  document.querySelectorAll('[data-page]').forEach(b => { if (b === button) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  for (const key of Object.keys(FILES)) $(key).hidden = key !== page;
  refresh(); restartPreview();
}));
for (const type of ['pointerdown', 'keydown']) document.addEventListener(type, () => { lastUse = Date.now(); }, true);
setInterval(() => {
  if (!token) return;
  if (Date.now() - lastUse > LOCK_AFTER && !busy) { lock('قُفلت اللوحة لعدم الاستخدام. تعديلاتك ما زالت هنا.'); return; }
  document.querySelectorAll('[data-ad]').forEach(chip => {   // a schedule may have just started or ended
    const [text, kind] = itemState(docs.ads.draft.items[chip.dataset.ad]);
    if (chip.textContent !== text) { chip.textContent = text; chip.className = 'chip ' + kind; restartPreview(); }
  });
}, 10000);
window.addEventListener('beforeunload', event => { if (dirty('ads') || dirty('apps')) event.preventDefault(); });

$('token-link').href = 'https://github.com/settings/personal-access-tokens/new?' + new URLSearchParams({
  name: 'Electro-Sat Dashboard', description: 'Edit announcements and apps for ' + REPO, target_name: OWNER, expires_in: '90', contents: 'write'
});
showGate();
