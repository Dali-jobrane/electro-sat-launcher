'use strict';
// Sign-in without a server: login.json holds the owner's GitHub token encrypted with the user name and
// password, which never leave the browser. The file is public, so its safety rests on the password: keep
// the length rule and the slow key derivation. GitHub itself checks the token on every write.
if (window.top !== window.self) { document.documentElement.remove(); throw new Error('Framing is not allowed'); }

const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const API = 'https://api.github.com';
const LOGIN_FILE = 'login.json';
const LOGIN_ROUNDS = 1000000;
const MIN_PASSWORD = 16;
const MAX_UPLOAD = 30 * 1024 * 1024;
const LOCK_AFTER = 15 * 60 * 1000;
const MAX_ITEMS = 10;
const COLORS = {gold: ['ذهبي', '#ffc45a'], red: ['أحمر', '#ff7a6b'], green: ['أخضر', '#6fdc97'], blue: ['أزرق', '#7dbbff']};
const SIZES = {small: [24, 13, 'صغير'], medium: [32, 16, 'متوسط'], large: [42, 20, 'كبير']};
const SPEEDS = {slow: [45, 'بطيئة'], normal: [70, 'عادية'], fast: [110, 'سريعة']};
const FILES = {ads: 'announcements.json', apps: 'catalog.json'};
const PAGES = ['ads', 'apps', 'versions', 'account'];

const $ = id => document.getElementById(id);
const encoder = new TextEncoder();
let token = null, page = 'ads', busy = false, lastUse = Date.now(), lastLoad = 0;
let notice = null;     // the result of the last action, shown until the next edit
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
  if (error.status === 409 || error.status === 422) return 'عُدّل من جهاز آخر منذ فتحته. اضغط «تراجع» لتحميل آخر نسخة ثم أعد التعديل.';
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
const changed = () => Object.keys(FILES).filter(dirty);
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
function linkProblem(value) {
  let url;
  try { url = new URL(value.trim()); } catch (_) { return 'الرابط غير مكتمل. يجب أن يبدأ بـ https.'; }
  if (url.protocol !== 'https:') return 'يجب أن يبدأ الرابط بـ https.';
  // "https://name.apk" is a file name typed as a site: no such address exists.
  if (/\.apk$/i.test(url.hostname) || !url.hostname.includes('.')) return 'هذا اسم ملف وليس عنوان موقع. انسخ الرابط كاملًا من المتصفح.';
  return '';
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
  for (const [i, a] of docs.apps.draft.entries()) {
    if (!a.name.trim()) return `أدخل اسم التطبيق ${i + 1}.`;
    if (docs.apps.draft.findIndex(b => b.name.trim() === a.name.trim()) !== i) return `الاسم «${a.name.trim()}» مكرر.`;
    const link = linkProblem(a.apkUrl) || (a.iconUrl && linkProblem(a.iconUrl));
    if (link) return `«${a.name.trim()}»: ${link}`;
  }
  return '';
}

/* ---------- screens ---------- */
function showGate(message = '', kind = '', form = '') {
  if ($('history').open) $('history').close();
  $('app').hidden = true; $('gate').hidden = false;
  form = form || (account ? 'login' : 'setup');
  for (const id of ['login', 'setup']) $(id).hidden = id !== form;
  $('relink').hidden = form === 'setup';
  $(form).querySelector('input').focus();
  say('gate-status', message, kind);
}
function lock(message = '') { token = null; showGate(message); }
function openPage(key) {
  page = key;
  document.querySelectorAll('[data-page]').forEach(b => { if (b.dataset.page === key) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  for (const name of PAGES) $(name).hidden = name !== key;
  $('preview').hidden = !FILES[key];
  document.querySelector('.desk').classList.toggle('solo', !FILES[key]);
  $('tv-home').hidden = key !== 'ads'; $('tv-store').hidden = key !== 'apps';
  $('account-title').textContent = account ? 'تغيير اسم المستخدم وكلمة السر' : 'اختر اسم مستخدم وكلمة سر';
  if (key === 'versions') loadVersions();
  refresh(); restartPreview();
}
async function enter(secret) {
  await checkOwner(secret);
  token = secret;
  try { for (const key of Object.keys(FILES)) if (!dirty(key)) await load(key); }
  catch (error) { token = null; throw error; }
  lastUse = lastLoad = Date.now();
  $('gate').hidden = true; $('app').hidden = false;
  render(); openPage(account ? page : 'account');
}
function refresh() {
  const waiting = changed();
  // The bar is there only while it has something to say or to do.
  $('footer').hidden = !waiting.length && !notice;
  $('publish').hidden = $('discard').hidden = !waiting.length;
  $('publish').disabled = $('discard').disabled = busy;
  if (notice) say('status', ...notice);
  else if (waiting.length) say('status', waiting.length > 1 ? 'تعديلات في الشريط والمتجر لم تُنشر.' : waiting[0] === 'ads' ? 'تعديلات في الشريط لم تُنشر.' : 'تعديلات في المتجر لم تُنشر.');
  else say('status', '');
}
let noticeTimer = 0;
function announce(text, kind = '') {
  notice = text ? [text, kind] : null;
  clearTimeout(noticeTimer);
  if (kind === 'good') noticeTimer = setTimeout(() => { notice = null; refresh(); }, 6000);
  refresh();
}
function edited() { announce(''); restartPreview(); }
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
function choice(name, options, value, pick, className = '') {
  return el('div', {className: 'choice ' + className}, ...options.map(([key, label, color]) => {
    const input = el('input', {type: 'radio', name, value: key, checked: key === value});
    input.addEventListener('change', () => pick(key));
    const face = el('span', {textContent: color ? '' : label});
    if (color) { face.style.setProperty('--c', color); input.setAttribute('aria-label', label); }
    return el('label', {}, input, face);
  }));
}
function tools(list, i, redraw, what) {
  const step = (sign, title, to) => {
    const button = el('button', {type: 'button', textContent: sign, disabled: to < 0 || to >= list.length, onclick: () => move(list, i, to, redraw)});
    button.setAttribute('aria-label', title);
    return button;
  };
  return [step('↑', 'تقديم ' + what, i - 1), step('↓', 'تأخير ' + what, i + 1),
    el('button', {type: 'button', className: 'danger', textContent: 'حذف', onclick: () => { list.splice(i, 1); redraw(); edited(); }})];
}
function renderAds() {
  const draft = docs.ads.draft, list = $('ad-list');
  $('active').checked = draft.active;
  $('active-note').textContent = draft.active ? 'يظهر أسفل الشاشة على كل الأجهزة' : 'متوقف، والشاشة بلا شريط';
  const pick = key => value => { draft[key] = value; edited(); };
  $('size').replaceChildren($('size').firstElementChild, choice('size', Object.entries(SIZES).map(([k, v]) => [k, v[2]]), draft.size, pick('size')));
  $('speed').replaceChildren($('speed').firstElementChild, choice('speed', Object.entries(SPEEDS).map(([k, v]) => [k, v[1]]), draft.speed, pick('speed')));
  $('add-ad').disabled = draft.items.length >= MAX_ITEMS;
  list.replaceChildren(...draft.items.map((item, i) => {
    const card = el('article'), state = el('span'), count = el('small', {className: 'count'});
    const mark = () => {
      const [text, kind] = itemState(item);
      state.textContent = text; state.className = 'state ' + kind;
      card.style.setProperty('--c', COLORS[item.color][1]);
      card.classList.toggle('off', !item.enabled);
      count.textContent = `${item.message.length} من 500`;
    };
    const on = el('input', {type: 'checkbox', checked: item.enabled});
    on.setAttribute('aria-label', `تشغيل الإعلان ${i + 1}`);
    on.addEventListener('change', () => { item.enabled = on.checked; mark(); edited(); });
    card.append(
      el('div', {className: 'row'}, on, state, ...tools(draft.items, i, renderAds, 'الإعلان')),
      field('نص الإعلان', bind(el('textarea', {rows: 2, maxLength: 500, dir: 'auto', placeholder: 'اكتب العرض أو الخبر هنا'}), item, 'message', mark), count),
      el('div', {className: 'fields'},
        field('الكلمة الملوّنة قبله', bind(el('input', {maxLength: 16, dir: 'auto', placeholder: 'OFFERS'}), item, 'label')),
        el('fieldset', {}, el('legend', {textContent: 'لونها'}),
          choice('color-' + i, Object.entries(COLORS).map(([k, v]) => [k, ...v]), item.color, value => { item.color = value; mark(); edited(); }, 'swatches'))));
    mark();
    return card;
  }));
  if (!draft.items.length) list.append(el('p', {className: 'empty', textContent: 'لا توجد إعلانات. أضف أول إعلان ليظهر الشريط.'}));
}
function appIcon(app) {
  const box = el('span', {className: 'icon', textContent: ([...app.name.trim()][0] || '?').toUpperCase()});
  if (app.iconUrl && !linkProblem(app.iconUrl)) {
    const image = el('img', {alt: '', referrerPolicy: 'no-referrer', src: directLink(app.iconUrl.trim())});
    image.addEventListener('load', () => box.replaceChildren(image));
  }
  return box;
}
function renderApps() {
  const apps = docs.apps.draft, list = $('app-list');
  list.replaceChildren(...apps.map((app, i) => {
    const title = el('b', {dir: 'auto'}), warning = el('span', {className: 'warn'});
    const open = el('a', {textContent: 'جرّب الرابط', target: '_blank', rel: 'noopener noreferrer'});
    let icon = appIcon(app);
    const mark = () => {
      title.textContent = app.name.trim() || 'تطبيق بلا اسم';
      const issue = app.apkUrl.trim() ? linkProblem(app.apkUrl) : '';
      warning.textContent = issue; warning.hidden = !issue;
      open.hidden = !app.apkUrl.trim() || !!issue;
      if (!open.hidden) open.href = app.apkUrl.trim();
      const next = appIcon(app); icon.replaceWith(next); icon = next;
    };
    const text = (name, key, props = {}, ...extra) => el('label', {}, name, bind(el('input', props), app, key, mark), ...extra);
    const upload = el('button', {type: 'button', className: 'outline', textContent: 'ارفع APK من هذا الجهاز', onclick: () => pickFile(app)});
    const card = el('article', {},
      el('div', {className: 'row'}, el('span', {className: 'app-id state'}, icon, title), ...tools(apps, i, renderApps, 'التطبيق')),
      text('الاسم', 'name', {maxLength: 80, dir: 'auto'}),
      text('رابط التنزيل', 'apkUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}, warning),
      el('div', {className: 'link-tools row'}, upload, open),
      el('details', {open: !!(app.version || app.description || app.iconUrl)}, el('summary', {textContent: 'الإصدار والوصف والأيقونة'}),
        el('div', {className: 'fields'},
          text('الإصدار', 'version', {maxLength: 32, dir: 'ltr', placeholder: '1.0.0'}, el('small', {textContent: 'زده عند رفع نسخة أحدث ليظهر زر التحديث على الأجهزة.'})),
          text('وصف قصير', 'description', {maxLength: 160, dir: 'auto'}),
          text('رابط الأيقونة', 'iconUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}, el('small', {textContent: 'اختياري. بدونه يظهر أول حرف من الاسم.'})))));
    mark();
    return card;
  }));
  if (!apps.length) list.append(el('p', {className: 'empty', textContent: 'المتجر فارغ. أضف أول تطبيق باسمه ورابطه.'}));
}

/* ---------- uploading an APK ---------- */
let uploadFor = null;
function pickFile(app) { uploadFor = app; $('file').value = ''; $('file').click(); }
$('file').addEventListener('change', async () => {
  const file = $('file').files[0], app = uploadFor;
  if (!file || !app || busy) return;
  if (file.size > MAX_UPLOAD) { announce('الملف أكبر من 30 ميغابايت. ضع رابطًا له بدلًا من رفعه.', 'bad'); return; }
  busy = true; announce('جارٍ رفع الملف… لا تغلق الصفحة.');
  let result;
  try {
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (bytes[0] !== 0x50 || bytes[1] !== 0x4b) throw new Error('apk');
    const base = (file.name.replace(/\.apk$/i, '').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^[-.]+|[-.]+$/g, '') || 'app').slice(0, 60);
    // A new name each time, and a link to this exact commit: neither can be served from an old cache.
    const name = `${base}-${Date.now().toString(36)}.apk`;
    const saved = await api(filePath('apps/' + name), {method: 'PUT', body: JSON.stringify({message: 'Upload ' + name + ' from dashboard', branch: 'main', content: await fileBase64(file)})});
    app.apkUrl = `https://raw.githubusercontent.com/${OWNER}/${REPO}/${saved.commit.sha}/apps/${name}`;
    if (!app.name.trim()) app.name = base;
    result = ['رُفع الملف ووُضع رابطه. اضغط «نشر» ليظهر في المتجر.', ''];
  } catch (error) { result = [error.message === 'apk' ? 'هذا الملف ليس تطبيق أندرويد (APK).' : explain(error), 'bad']; }
  busy = false; if (docs.apps) renderApps(); restartPreview(); announce(...result);
});
const fileBase64 = file => new Promise((resolve, reject) => {
  const reader = new FileReader();
  reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1));
  reader.onerror = () => reject(reader.error);
  reader.readAsDataURL(file);
});

/* ---------- launcher versions ---------- */
const when = value => new Date(value).toLocaleString('ar-TN', {day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit'});
async function loadVersions() {
  say('version-status', 'جارٍ التحميل…');
  try {
    const list = (await api(`/repos/${OWNER}/${REPO}/releases?per_page=20`)).filter(release => !release.draft);
    let official = 0;
    try { official = (await api(`/repos/${OWNER}/${REPO}/releases/latest`)).id; } catch (error) { if (error.status !== 404) throw error; }
    renderVersions(list, official);
    say('version-status', '');
  } catch (error) { say('version-status', explain(error), 'bad'); }
}
function renderVersions(list, official) {
  $('version-list').replaceChildren(...list.map(release => {
    const isOfficial = release.id === official, file = release.assets.find(asset => asset.name.endsWith('.apk'));
    const downloads = release.assets.reduce((sum, asset) => sum + asset.download_count, 0);
    const buttons = el('div', {className: 'row'});
    if (!isOfficial && file) buttons.append(el('button', {type: 'button', className: 'outline', textContent: 'اجعلها النسخة الرسمية', onclick: event => makeOfficial(release, event.target)}));
    if (file && file.browser_download_url.startsWith('https://github.com/')) buttons.append(el('a', {href: file.browser_download_url, textContent: 'تنزيل', rel: 'noopener noreferrer'}));
    const card = el('article', {},
      el('div', {className: 'row'}, el('span', {className: 'version-name', dir: 'ltr', textContent: release.tag_name.replace(/^v/, '')}),
        el('span', {className: 'state ' + (isOfficial ? 'live' : ''), textContent: isOfficial ? 'الرسمية عند الزبائن' : release.prerelease ? 'تجريبية' : 'سابقة'})),
      el('div', {className: 'facts'}, el('span', {textContent: when(release.published_at)}), el('span', {textContent: `مرات التنزيل: ${downloads}`})), buttons);
    if (isOfficial) card.style.setProperty('--c', 'var(--good)');
    return card;
  }));
  if (!list.length) $('version-list').append(el('p', {className: 'empty', textContent: 'لا توجد نسخ منشورة بعد.'}));
}
async function makeOfficial(release, button) {
  const name = release.tag_name.replace(/^v/, '');
  if (!confirm(`ستصبح ${name} النسخة الرسمية، وستعرض أجهزة الزبائن الأقدم منها التحديث إليها. هل جرّبتها على تلفاز وتريد المتابعة؟`)) return;
  button.disabled = true; busy = true; say('version-status', 'جارٍ النشر…');
  let failure = '';
  try { await api(`/repos/${OWNER}/${REPO}/releases/${release.id}`, {method: 'PATCH', body: JSON.stringify({prerelease: false, make_latest: 'true'})}); }
  catch (error) { failure = explain(error); }
  busy = false; button.disabled = false;
  if (failure) { say('version-status', failure, 'bad'); return; }
  await loadVersions();
  say('version-status', `${name} هي النسخة الرسمية الآن.`, 'good');
}

/* ---------- earlier publications ---------- */
async function openHistory(key) {
  $('history-title').textContent = key === 'ads' ? 'سجل الشريط' : 'سجل المتجر';
  $('history-list').replaceChildren();
  say('history-status', 'جارٍ التحميل…');
  $('history').showModal();
  try {
    const list = await api(`/repos/${OWNER}/${REPO}/commits?sha=main&per_page=15&path=${FILES[key]}`);
    $('history-list').replaceChildren(...list.map((entry, i) => el('button', {type: 'button', onclick: () => restore(key, entry)},
      when(entry.commit.author.date), el('span', {textContent: i ? 'استرجاع' : 'المنشور الآن'}))));
    say('history-status', list.length ? '' : 'لم يُنشر شيء بعد.');
  } catch (error) { say('history-status', explain(error), 'bad'); }
}
async function restore(key, entry) {
  say('history-status', 'جارٍ التحميل…');
  try {
    const file = await api(filePath(FILES[key]) + '?ref=' + encodeURIComponent(entry.sha));
    docs[key].draft = codecs[key].read(JSON.parse(new TextDecoder().decode(fromBase64(file.content))));
    $('history').close();
    render();
    announce(dirty(key) ? `وُضعت نسخة ${when(entry.commit.author.date)}. اضغط «نشر» لاعتمادها.` : '');
  } catch (error) { say('history-status', explain(error), 'bad'); }
}
document.querySelectorAll('[data-history]').forEach(button => button.addEventListener('click', () => openHistory(button.dataset.history)));
$('history-close').addEventListener('click', () => $('history').close());

/* ---------- preview: same rules as AnnouncementBar.java ---------- */
let previewFrame = 0;
function restartPreview() {
  cancelAnimationFrame(previewFrame);
  if ($('app').hidden) return;
  if (page === 'apps') { previewStore(); return; }
  if (page !== 'ads') return;
  const draft = docs.ads.draft, strip = $('strip');
  const live = draft.active ? draft.items.filter(item => itemState(item)[1] === 'live') : [];
  $('bar').hidden = !live.length;
  $('tv').style.setProperty('--lift', live.length ? SIZES[draft.size][0] + 'px' : '0px');
  $('tv-note').textContent = live.length ? 'معاينة لشاشة التلفاز. الشريط مكبّر قليلًا هنا لتقرأه.' : draft.active ? 'لا يوجد إعلان مفعّل، فالشريط مخفي.' : 'الشريط متوقف، وهكذا تبدو الشاشة.';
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
    const moved = (now - start) / 1000 * SPEEDS[draft.speed][0] % width;
    strip.style.transform = `translateX(${rtl ? moved : -moved}px)`;
    previewFrame = requestAnimationFrame(tick);
  };
  previewFrame = requestAnimationFrame(tick);
}

function previewStore() {
  const apps = docs.apps.draft.filter(app => app.name.trim());
  $('tv-apps').replaceChildren(...apps.slice(0, 8).map(app => el('div', {}, appIcon(app), el('b', {dir: 'auto', textContent: app.name.trim()}), el('em', {textContent: 'تثبيت'}))));
  $('tv-note').textContent = apps.length ? 'هكذا يظهر المتجر على التلفاز.' : 'المتجر فارغ على التلفاز.';
}
function tickClock() { document.querySelector('.tv-clock').textContent = new Date().toLocaleTimeString('en-GB', {hour: '2-digit', minute: '2-digit'}); }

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
$('reveal').addEventListener('click', () => {
  const show = $('password').type === 'password';
  $('password').type = show ? 'text' : 'password';
  $('reveal').textContent = show ? 'إخفاء كلمة السر' : 'إظهار كلمة السر';
  $('reveal').setAttribute('aria-pressed', show);
});
$('lock').addEventListener('click', () => lock());
$('publish').addEventListener('click', async () => {
  const keys = changed();
  if (busy || !keys.length) return;
  for (const key of keys) {
    const issue = problem(key);
    if (issue) { if (page !== key) openPage(key); announce(issue, 'bad'); return; }
  }
  busy = true; announce('جارٍ النشر…');
  let result = ['نُشر. يصل إلى الأجهزة خلال ثوانٍ.', 'good'];
  try {
    for (const key of keys) {
      const doc = docs[key], body = pretty(codecs[key].write(doc.draft));
      const saved = await api(filePath(FILES[key]), {method: 'PUT', body: JSON.stringify({
        message: 'Update ' + FILES[key] + ' from dashboard', branch: 'main', sha: doc.sha, content: toBase64(encoder.encode(body))
      })});
      doc.sha = saved.content.sha; doc.saved = body;
    }
  } catch (error) { result = [explain(error), 'bad']; }
  busy = false; announce(...result);
});
async function reloadAll() {
  busy = true; announce('جارٍ التحميل…');
  let failure = '';
  try { for (const key of Object.keys(FILES)) await load(key); lastLoad = Date.now(); render(); } catch (error) { failure = explain(error); }
  busy = false; announce(failure, 'bad');
}
$('discard').addEventListener('click', () => {
  if (confirm('ستُحذف تعديلاتك غير المنشورة وتُحمّل آخر نسخة منشورة. هل تتابع؟')) reloadAll();
});
// Coming back to an open page shows what another device published meanwhile.
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && token && !busy && !changed().length && Date.now() - lastLoad > 60000) reloadAll();
});
$('reload-versions').addEventListener('click', loadVersions);
$('active').addEventListener('change', event => { docs.ads.draft.active = event.target.checked; renderAds(); edited(); });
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
tickClock();
setInterval(() => {
  tickClock();
  if (token && !busy && Date.now() - lastUse > LOCK_AFTER) lock('قُفلت اللوحة لعدم الاستخدام. تعديلاتك ما زالت هنا.');
}, 10000);
window.addEventListener('beforeunload', event => { if (busy || changed().length) event.preventDefault(); });

localStorage.removeItem('electro-sat-dashboard-vault');   // left by the first version of this page
$('token-link').href = 'https://github.com/settings/personal-access-tokens/new?' + new URLSearchParams({
  name: 'Electro-Sat Dashboard', description: 'Edit announcements and apps for ' + REPO, target_name: OWNER, expires_in: '366', contents: 'write'
});
readAccount().then(() => showGate(), () => showGate('تعذر الاتصال بـ GitHub. تحقق من الإنترنت ثم أعد تحميل الصفحة.', 'bad', 'login'));
