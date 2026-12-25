'use strict';
// The page of the dashboard. Everything goes through server/worker.js, which holds the GitHub token and
// checks each request against the signed-in user's rights. Hiding a section here is only for tidiness.
if (window.top !== window.self) { document.documentElement.remove(); throw new Error('Framing is not allowed'); }

const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const SERVER = 'https://electro-sat-dashboard.asg-estca.workers.dev';
const KEY_ROUNDS = 600000;
const MIN_PASSWORD = 12;
const MAX_UPLOAD = 30 * 1024 * 1024;
const LOCK_AFTER = 15 * 60 * 1000;
const MAX_ITEMS = 10;
const COLORS = {gold: ['ذهبي', '#ffc45a'], red: ['أحمر', '#ff7a6b'], green: ['أخضر', '#6fdc97'], blue: ['أزرق', '#7dbbff']};
const SIZES = {small: [24, 13, 'صغير'], medium: [32, 16, 'متوسط'], large: [42, 20, 'كبير']};
const SPEEDS = {slow: [45, 'بطيئة'], normal: [70, 'عادية'], fast: [110, 'سريعة']};
const FILES = {ads: 'announcements.json', apps: 'catalog.json'};
const RIGHTS = {ads: 'الشريط', apps: 'المتجر', versions: 'النسخ'};
const PAGES = ['ads', 'apps', 'versions', 'users', 'account'];

/* ---------- languages: Arabic is written in the code, lang.js holds the other two ---------- */
const LOCALES = {ar: 'ar-TN', fr: 'fr-FR', en: 'en-GB'};
let language = 'ar';
try { if (LOCALES[localStorage.getItem('language')]) language = localStorage.getItem('language'); } catch (_) { /* storage may be blocked */ }
function t(text, ...values) {
  const known = WORDS[text];
  return (language === 'ar' || !known ? text : known[language === 'fr' ? 0 : 1]).replace(/\{(\d)\}/g, (_, i) => values[i]);
}
// The page's own Arabic, noted before anything is drawn into it.
const pageTexts = [];
{
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (walker.nextNode()) if (/[\u0600-\u06ff]/.test(walker.currentNode.data)) pageTexts.push([walker.currentNode, 'data', walker.currentNode.data]);
  for (const node of document.querySelectorAll('[aria-label]')) pageTexts.push([node, 'ariaLabel', node.getAttribute('aria-label')]);
  pageTexts.push([document, 'title', document.title]);
}
function translatePage() {
  document.documentElement.lang = language;
  document.documentElement.dir = language === 'ar' ? 'rtl' : 'ltr';
  for (const [node, key, text] of pageTexts) {
    const [, before, words, after] = text.match(/^(\s*)([^]*?)(\s*)$/);
    node[key] = before + t(words.replace(/\s+/g, ' ')) + after;
  }
  for (const picker of document.querySelectorAll('.language')) picker.value = language;
}

const $ = id => document.getElementById(id);
const encoder = new TextEncoder();
let session = null, me = null, page = 'ads', busy = false, lastUse = Date.now(), lastLoad = 0;
let notice = null;     // the result of the last action, shown until the next edit
const docs = {ads: null, apps: null};   // each: {draft, saved, sha}
let oldLogin = null;   // login.json, from before there was a server: read once to move the owner over
let renewal = null;    // the owner's name and key, kept to link again when the GitHub token has expired

/* ---------- helpers ---------- */
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}
function say(id, text, kind = '') { $(id).textContent = text; $(id).className = 'status ' + kind; }
const fromBase64 = text => Uint8Array.from(atob(text.replace(/\s/g, '')), c => c.charCodeAt(0));
const pretty = data => JSON.stringify(data, null, 2) + '\n';

/* ---------- signing in ---------- */
const userId = name => name.normalize('NFKC').trim().toLowerCase();
async function derive(password, salt, rounds) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(password.normalize('NFKC')), 'PBKDF2', false, ['deriveBits']);
  return new Uint8Array(await crypto.subtle.deriveBits({name: 'PBKDF2', hash: 'SHA-256', salt, iterations: rounds}, base, 256));
}
// The server gets this slow hash, never the password itself.
async function passwordKey(name, password) {
  const bytes = await derive(password, encoder.encode('electro-sat-dashboard|' + userId(name)), KEY_ROUNDS);
  return [...bytes].map(b => b.toString(16).padStart(2, '0')).join('');
}
async function openOldLogin(name, password) {
  const key = await crypto.subtle.importKey('raw', await derive(password, fromBase64(oldLogin.salt), oldLogin.rounds), 'AES-GCM', false, ['decrypt']);
  const plain = await crypto.subtle.decrypt({name: 'AES-GCM', iv: fromBase64(oldLogin.iv), additionalData: encoder.encode(userId(name))}, key, fromBase64(oldLogin.data));
  return new TextDecoder().decode(plain);
}

/* ---------- the server ---------- */
class ServerError extends Error { constructor(status, code) { super(code); this.status = status; this.code = code; } }
async function server(method, path, data) {
  const headers = session ? {Authorization: 'Bearer ' + session} : {};
  if (data !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch(SERVER + path, {method, headers, cache: 'no-store', credentials: 'omit', redirect: 'error',
    body: data === undefined ? undefined : typeof data === 'string' ? data : JSON.stringify(data)});
  const answer = await response.json().catch(() => ({}));
  if (response.ok) return answer;
  const error = new ServerError(response.status, answer.error || '');
  if (error.code === 'session' && session) setTimeout(() => lock(t('انتهت جلستك أو تغيّر حسابك. ادخل من جديد.')));
  if (error.code === 'link' && me && me.owner) setTimeout(() => showGate(t('انتهى الربط مع GitHub. اربطه مرة واحدة، وتبقى كلمة السر والمستخدمون كما هم.'), 'bad', 'setup'));
  throw error;
}
const REASONS = {
  password: 'اسم المستخدم أو كلمة السر غير صحيحة.',
  disabled: 'هذا الحساب موقوف. اتصل بصاحب اللوحة.',
  wait: 'محاولات كثيرة. انتظر 15 دقيقة ثم حاول من جديد.',
  session: 'انتهت جلستك. ادخل من جديد.',
  right: 'لا تملك صلاحية هذا القسم.',
  link: 'انتهى الربط مع GitHub. على صاحب اللوحة أن يدخل ويجدده.',
  token: 'هذا الرمز لا يصلح. أنشئه من حساب Dali-jobrane بصلاحية الكتابة على electro-sat-launcher.',
  changed: 'عُدّل من جهاز آخر منذ فتحته. اضغط «تراجع» لتحميل آخر نسخة ثم أعد التعديل.',
  taken: 'اسم المستخدم هذا موجود. اختر اسمًا آخر.',
  name: 'اسم المستخدم يجب أن يكون بين 3 و40 حرفًا.',
  full: 'وصلت إلى الحد الأقصى من المستخدمين.',
  content: 'رفض الخادم محتوى غير صالح. راجع النصوص والروابط.',
  size: 'الملف أكبر من المسموح.',
  github: 'لم يستجب GitHub. حاول بعد قليل.',
  missing: 'لم يعد هذا موجودًا. حدّث الصفحة.'
};
function explain(error) {
  if (error.name === 'OperationError') return t(REASONS.password);
  if (REASONS[error.code]) return t(REASONS[error.code]);
  if (error.status) return t('حدث خطأ في الخادم ({0}). حاول بعد قليل.', error.status);
  return t('تعذر الاتصال بالخادم. تحقق من الإنترنت ثم أعد المحاولة.');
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
  ads: {read: readAds, write: writeAds},
  apps: {
    read: raw => (Array.isArray(raw.apps) ? raw.apps : []).map(a => Object.fromEntries(APP_FIELDS.map(key => [key, String(a[key] || '')]))),
    write: apps => ({apps: apps.map(a => {
      const out = Object.fromEntries(APP_FIELDS.map(key => [key, a[key].trim()]));
      out.apkUrl = directLink(out.apkUrl); out.iconUrl = directLink(out.iconUrl);
      return out;
    })})
  }
};
const changed = () => !me ? [] : Object.keys(FILES).filter(dirty);
const dirty = key => !!docs[key] && pretty(codecs[key].write(docs[key].draft)) !== docs[key].saved;
async function load(key) {
  const file = await server('GET', '/file/' + key), draft = codecs[key].read(file.data);
  docs[key] = {draft, sha: file.sha, saved: pretty(codecs[key].write(draft))};
}
function linkProblem(value) {
  let url;
  try { url = new URL(value.trim()); } catch (_) { return t('الرابط غير مكتمل. يجب أن يبدأ بـ https.'); }
  if (url.protocol !== 'https:') return t('يجب أن يبدأ الرابط بـ https.');
  // "https://name.apk" is a file name typed as a site: no such address exists.
  if (/\.apk$/i.test(url.hostname) || !url.hostname.includes('.')) return t('هذا اسم ملف وليس عنوان موقع. انسخ الرابط كاملًا من المتصفح.');
  return '';
}
function problem(key) {
  if (key === 'ads') {
    const {items, active} = docs.ads.draft;
    for (const [i, item] of items.entries()) {
      if (item.enabled && !item.message.trim()) return t('اكتب نص الإعلان {0} أو عطّله.', i + 1);
    }
    if (active && !items.some(item => item.enabled)) return t('فعّل إعلانًا واحدًا على الأقل، أو أوقف الشريط.');
    return '';
  }
  for (const [i, a] of docs.apps.draft.entries()) {
    if (!a.name.trim()) return t('أدخل اسم التطبيق {0}.', i + 1);
    if (docs.apps.draft.findIndex(b => b.name.trim() === a.name.trim()) !== i) return t('الاسم «{0}» مكرر.', a.name.trim());
    const link = linkProblem(a.apkUrl) || (a.iconUrl && linkProblem(a.iconUrl));
    if (link) return `«${a.name.trim()}»: ${link}`;
  }
  return '';
}

/* ---------- screens ---------- */
function showGate(message = '', kind = '', form = 'login') {
  for (const id of ['history', 'transfer']) if ($(id).open) $(id).close();
  $('app').hidden = true; $('gate').hidden = false;
  for (const id of ['login', 'setup']) $(id).hidden = id !== form;
  $('relink').hidden = form === 'setup';
  $('setup-account').hidden = !!renewal;
  for (const id of ['setup-user', 'setup-pass']) $(id).required = !renewal;
  $(form).querySelector('input').focus();
  say('gate-status', message, kind);
}
function lock(message = '') {
  if (session) server('POST', '/logout').catch(() => {});
  session = null; renewal = null;
  $('user-list').replaceChildren(); $('log').replaceChildren(); $('new-login').hidden = true;
  showGate(message);
}
const allowed = key => key === 'account' || (key === 'users' ? me.owner : me.rights.includes(key));
function openPage(key) {
  if (!allowed(key)) key = PAGES.find(allowed);
  page = key;
  document.querySelectorAll('[data-page]').forEach(b => { b.hidden = !allowed(b.dataset.page); if (b.dataset.page === key) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  for (const name of PAGES) $(name).hidden = name !== key;
  $('preview').hidden = !FILES[key];
  document.querySelector('.desk').classList.toggle('solo', !FILES[key]);
  $('tv-home').hidden = key !== 'ads'; $('tv-store').hidden = key !== 'apps';
  if (key === 'versions') loadVersions();
  if (key === 'users') loadUsers();
  refresh(); restartPreview();
}
async function enter(answer) {
  // Someone else's unpublished edits are not shown to the next person who signs in here.
  if (me && me.name !== answer.user.name) docs.ads = docs.apps = null;
  session = answer.session; me = answer.user;
  try { for (const key of Object.keys(FILES)) if (allowed(key) && !dirty(key)) await load(key); }
  catch (error) { if (!(error.code === 'link' && me.owner)) session = null; throw error; }
  for (const key of Object.keys(FILES)) if (!allowed(key)) docs[key] = null;
  lastUse = lastLoad = Date.now();
  $('gate').hidden = true; $('app').hidden = false;
  $('who').textContent = me.name;
  $('no-rights').hidden = me.owner || !!me.rights.length;
  openPage(page); render();
}
function refresh() {
  const waiting = changed();
  // The bar is there only while it has something to say or to do.
  $('footer').hidden = !waiting.length && !notice;
  $('publish').hidden = $('discard').hidden = !waiting.length;
  $('publish').disabled = $('discard').disabled = busy;
  if (notice) say('status', ...notice);
  else if (waiting.length) say('status', waiting.length > 1 ? t('تعديلات في الشريط والمتجر لم تُنشر.') : waiting[0] === 'ads' ? t('تعديلات في الشريط لم تُنشر.') : t('تعديلات في المتجر لم تُنشر.'));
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
function render() { if (docs.ads) renderAds(); if (docs.apps) renderApps(); restartPreview(); }

function field(title, input, extra) { return el('label', {}, title, input, ...(extra ? [extra] : [])); }
function bind(input, target, key, after = () => {}) {
  input.value = target[key];
  input.addEventListener('input', () => { target[key] = input.value; after(); edited(); });
  return input;
}
function itemState(item) {
  if (!item.enabled) return [t('معطّل'), ''];
  if (!item.message.trim()) return [t('بلا نص'), 'error'];
  return docs.ads.draft.active ? [t('يظهر الآن'), 'live'] : [t('جاهز، والشريط متوقف'), ''];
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
  return [step('↑', t('تقديم {0}', what), i - 1), step('↓', t('تأخير {0}', what), i + 1),
    el('button', {type: 'button', className: 'danger', textContent: t('حذف'), onclick: () => { list.splice(i, 1); redraw(); edited(); }})];
}
function renderAds() {
  const draft = docs.ads.draft, list = $('ad-list');
  $('active').checked = draft.active;
  $('active-note').textContent = draft.active ? t('يظهر أسفل الشاشة على كل الأجهزة') : t('متوقف، والشاشة بلا شريط');
  const pick = key => value => { draft[key] = value; edited(); };
  $('size').replaceChildren($('size').firstElementChild, choice('size', Object.entries(SIZES).map(([k, v]) => [k, t(v[2])]), draft.size, pick('size')));
  $('speed').replaceChildren($('speed').firstElementChild, choice('speed', Object.entries(SPEEDS).map(([k, v]) => [k, t(v[1])]), draft.speed, pick('speed')));
  $('add-ad').disabled = draft.items.length >= MAX_ITEMS;
  list.replaceChildren(...draft.items.map((item, i) => {
    const card = el('article'), state = el('span'), count = el('small', {className: 'count'});
    const mark = () => {
      const [text, kind] = itemState(item);
      state.textContent = text; state.className = 'state ' + kind;
      card.style.setProperty('--c', COLORS[item.color][1]);
      card.classList.toggle('off', !item.enabled);
      count.textContent = t('{0} من 500', item.message.length);
    };
    const on = el('input', {type: 'checkbox', checked: item.enabled});
    on.setAttribute('aria-label', t('تشغيل الإعلان {0}', i + 1));
    on.addEventListener('change', () => { item.enabled = on.checked; mark(); edited(); });
    card.append(
      el('div', {className: 'row'}, on, state, ...tools(draft.items, i, renderAds, t('الإعلان'))),
      field(t('نص الإعلان'), bind(el('textarea', {rows: 2, maxLength: 500, dir: 'auto', placeholder: t('اكتب العرض أو الخبر هنا')}), item, 'message', mark), count),
      el('div', {className: 'fields'},
        field(t('الكلمة الملوّنة قبله'), bind(el('input', {maxLength: 16, dir: 'auto', placeholder: 'OFFERS'}), item, 'label')),
        el('fieldset', {}, el('legend', {textContent: t('لونها')}),
          choice('color-' + i, Object.entries(COLORS).map(([k, [label, code]]) => [k, t(label), code]), item.color, value => { item.color = value; mark(); edited(); }, 'swatches'))));
    mark();
    return card;
  }));
  if (!draft.items.length) list.append(el('p', {className: 'empty', textContent: t('لا توجد إعلانات. أضف أول إعلان ليظهر الشريط.')}));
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
    const open = el('a', {textContent: t('جرّب الرابط'), target: '_blank', rel: 'noopener noreferrer'});
    let icon = appIcon(app);
    const mark = () => {
      title.textContent = app.name.trim() || t('تطبيق بلا اسم');
      const issue = app.apkUrl.trim() ? linkProblem(app.apkUrl) : '';
      warning.textContent = issue; warning.hidden = !issue;
      open.hidden = !app.apkUrl.trim() || !!issue;
      if (!open.hidden) open.href = app.apkUrl.trim();
      const next = appIcon(app); icon.replaceWith(next); icon = next;
    };
    const text = (name, key, props = {}, ...extra) => el('label', {}, name, bind(el('input', props), app, key, mark), ...extra);
    const upload = el('button', {type: 'button', className: 'outline', textContent: t('ارفع APK من هذا الجهاز'), onclick: () => pickFile(app)});
    const card = el('article', {},
      el('div', {className: 'row'}, el('span', {className: 'app-id state'}, icon, title), ...tools(apps, i, renderApps, t('التطبيق'))),
      text(t('الاسم'), 'name', {maxLength: 80, dir: 'auto'}),
      text(t('رابط التنزيل'), 'apkUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}, warning),
      el('div', {className: 'link-tools row'}, upload, open),
      el('details', {open: !!(app.version || app.description || app.iconUrl)}, el('summary', {textContent: t('الإصدار والوصف والأيقونة')}),
        el('div', {className: 'fields'},
          text(t('الإصدار'), 'version', {maxLength: 32, dir: 'ltr', placeholder: '1.0.0'}, el('small', {textContent: t('زده عند رفع نسخة أحدث ليظهر زر التحديث على الأجهزة.')})),
          text(t('وصف قصير'), 'description', {maxLength: 160, dir: 'auto'}),
          text(t('رابط الأيقونة'), 'iconUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}, el('small', {textContent: t('اختياري. بدونه يظهر أول حرف من الاسم.')})))));
    mark();
    return card;
  }));
  if (!apps.length) list.append(el('p', {className: 'empty', textContent: t('المتجر فارغ. أضف أول تطبيق باسمه ورابطه.')}));
}

/* ---------- uploading an APK ---------- */
let uploadFor = null;
function pickFile(app) { uploadFor = app; $('file').value = ''; $('file').click(); }
$('file').addEventListener('change', async () => {
  const file = $('file').files[0], app = uploadFor;
  if (!file || !app || busy) return;
  if (file.size > MAX_UPLOAD) { announce(t('الملف أكبر من 30 ميغابايت. ضع رابطًا له بدلًا من رفعه.'), 'bad'); return; }
  busy = true; announce(t('جارٍ رفع الملف… لا تغلق الصفحة.'));
  let result;
  try {
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (bytes[0] !== 0x50 || bytes[1] !== 0x4b) throw new Error('apk');
    const base = (file.name.replace(/\.apk$/i, '').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^[-.]+|[-.]+$/g, '') || 'app').slice(0, 60);
    // A new name each time: the old file is never served from a cache.
    const name = `${base}-${Date.now().toString(36)}.apk`;
    app.apkUrl = (await server('POST', '/upload/' + name, await fileBase64(file))).url;
    if (!app.name.trim()) app.name = base;
    result = [t('رُفع الملف ووُضع رابطه. اضغط «نشر» ليظهر في المتجر.'), ''];
  } catch (error) { result = [error.message === 'apk' ? t('هذا الملف ليس تطبيق أندرويد (APK).') : explain(error), 'bad']; }
  busy = false; if (docs.apps) renderApps(); restartPreview(); announce(...result);
});
const fileBase64 = file => new Promise((resolve, reject) => {
  const reader = new FileReader();
  reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1));
  reader.onerror = () => reject(reader.error);
  reader.readAsDataURL(file);
});

/* ---------- launcher versions ---------- */
const when = value => new Date(value).toLocaleString(LOCALES[language], {day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit'});
async function loadVersions() {
  say('version-status', t('جارٍ التحميل…'));
  try {
    renderVersions(await server('GET', '/releases'));
    say('version-status', '');
  } catch (error) { say('version-status', explain(error), 'bad'); }
}
function renderVersions(list) {
  $('version-list').replaceChildren(...list.map(release => {
    const buttons = el('div', {className: 'row'});
    if (!release.official && release.url) buttons.append(el('button', {type: 'button', className: 'outline', textContent: t('اجعلها النسخة الرسمية'), onclick: event => makeOfficial(release, event.target)}));
    if (release.url.startsWith('https://github.com/')) buttons.append(el('a', {href: release.url, textContent: t('تنزيل'), rel: 'noopener noreferrer'}));
    const card = el('article', {},
      el('div', {className: 'row'}, el('span', {className: 'version-name', dir: 'ltr', textContent: release.name}),
        el('span', {className: 'state ' + (release.official ? 'live' : ''), textContent: release.official ? t('الرسمية عند الزبائن') : release.test ? t('تجريبية') : t('سابقة')})),
      el('div', {className: 'facts'}, el('span', {textContent: when(release.date)}), el('span', {textContent: t('مرات التنزيل: {0}', release.downloads)})), buttons);
    if (release.official) card.style.setProperty('--c', 'var(--good)');
    return card;
  }));
  if (!list.length) $('version-list').append(el('p', {className: 'empty', textContent: t('لا توجد نسخ منشورة بعد.')}));
}
async function makeOfficial(release, button) {
  const name = release.name;
  if (!confirm(t('ستصبح {0} النسخة الرسمية، وستعرض أجهزة الزبائن الأقدم منها التحديث إليها. هل جرّبتها على تلفاز وتريد المتابعة؟', name))) return;
  button.disabled = true; busy = true; say('version-status', t('جارٍ النشر…'));
  let failure = '';
  try { await server('POST', `/releases/${release.id}/official`); }
  catch (error) { failure = explain(error); }
  busy = false; button.disabled = false;
  if (failure) { say('version-status', failure, 'bad'); return; }
  await loadVersions();
  say('version-status', t('{0} هي النسخة الرسمية الآن.', name), 'good');
}

/* ---------- earlier publications ---------- */
async function openHistory(key) {
  $('history-title').textContent = key === 'ads' ? t('سجل الشريط') : t('سجل المتجر');
  $('history-list').replaceChildren();
  say('history-status', t('جارٍ التحميل…'));
  $('history').showModal();
  try {
    const list = await server('GET', '/history/' + key);
    $('history-list').replaceChildren(...list.map((entry, i) => el('button', {type: 'button', onclick: () => restore(key, entry)},
      el('div', {}, when(entry.date), el('small', {textContent: entry.user})), el('span', {textContent: i ? t('استرجاع') : t('المنشور الآن')}))));
    say('history-status', list.length ? '' : t('لم يُنشر شيء بعد.'));
  } catch (error) { say('history-status', explain(error), 'bad'); }
}
async function restore(key, entry) {
  say('history-status', t('جارٍ التحميل…'));
  try {
    docs[key].draft = codecs[key].read((await server('GET', `/file/${key}?ref=${encodeURIComponent(entry.ref)}`)).data);
    $('history').close();
    render();
    announce(dirty(key) ? t('وُضعت نسخة {0}. اضغط «نشر» لاعتمادها.', when(entry.date)) : '');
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
  $('tv-note').textContent = live.length ? t('معاينة لشاشة التلفاز. الشريط مكبّر قليلًا هنا لتقرأه.') : draft.active ? t('لا يوجد إعلان مفعّل، فالشريط مخفي.') : t('الشريط متوقف، وهكذا تبدو الشاشة.');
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
  $('tv-apps').replaceChildren(...apps.slice(0, 8).map(app => el('div', {}, appIcon(app), el('b', {dir: 'auto', textContent: app.name.trim()}), el('em', {textContent: t('تثبيت')}))));
  $('tv-note').textContent = apps.length ? t('هكذا يظهر المتجر على التلفاز.') : t('المتجر فارغ على التلفاز.');
}
function tickClock() { document.querySelector('.tv-clock').textContent = new Date().toLocaleTimeString('en-GB', {hour: '2-digit', minute: '2-digit'}); }

/* ---------- actions ---------- */
async function working(form, task) {
  const controls = form.querySelectorAll('button,input');
  controls.forEach(c => { c.disabled = true; });
  say('gate-status', t('جارٍ التحقق…'));
  try { await task(); say('gate-status', ''); form.reset(); }
  catch (error) { say('gate-status', explain(error), 'bad'); }
  finally { controls.forEach(c => { c.disabled = false; }); }
}
$('login').addEventListener('submit', event => {
  event.preventDefault();
  const name = $('user').value, password = $('password').value;
  working($('login'), async () => {
    const secret = oldLogin && await openOldLogin(name, password);
    const key = await passwordKey(name, password);
    const answer = secret ? await server('POST', '/link', {name, key, token: secret}) : await server('POST', '/login', {name, key});
    oldLogin = null;
    renewal = answer.user.owner ? {name, key} : null;
    await enter(answer);
  });
});
$('setup').addEventListener('submit', event => {
  event.preventDefault();
  const secret = $('token').value.trim(), name = $('setup-user').value, password = $('setup-pass').value;
  const issue = !secret.startsWith('github_pat_') ? t('استخدم رمزًا من نوع Fine-grained يبدأ بـ github_pat_ لأنه محصور بمستودع واحد.') : renewal ? '' : weak(name, password);
  if (issue) { say('gate-status', issue, 'bad'); return; }
  working($('setup'), async () => {
    const identity = renewal || {name, key: await passwordKey(name, password)};
    session = null;
    const answer = await server('POST', '/link', {...identity, token: secret});
    oldLogin = null; renewal = identity;
    await enter(answer);
  });
});
$('relink').addEventListener('click', () => { renewal = null; showGate(t('إن كنت مستخدمًا أضافك صاحب اللوحة، فاطلب منه كلمة سر جديدة. الخطوات التالية لصاحب اللوحة وحده.'), '', 'setup'); });
function strongPassword() {
  const letters = 'abcdefghjkmnpqrstuvwxyz23456789', pick = () => {   // no look-alikes such as l and 1
    for (;;) { const [n] = crypto.getRandomValues(new Uint8Array(1)); if (n < 248) return letters[n % 31]; }
  };
  return Array.from({length: 4}, () => Array.from({length: 4}, pick).join('')).join('-');
}
function weak(name, password) {
  return name.trim().length < 3 ? t(REASONS.name)
    : [...password].length < MIN_PASSWORD ? t('كلمة السر قصيرة: {0} من {1} حرفًا.', [...password].length, MIN_PASSWORD)
    : new Set(password).size < 6 || /^\d+$/.test(password) || password.toLowerCase().includes(userId(name)) ? t('كلمة السر سهلة التخمين. نوّع الأحرف ولا تضع فيها اسم المستخدم.') : '';
}
$('account-form').addEventListener('submit', async event => {
  event.preventDefault();
  const password = $('new-pass').value, issue = password !== $('new-again').value ? t('كلمتا السر غير متطابقتين.') : weak(me.name, password);
  if (issue) { say('account-status', issue, 'bad'); return; }
  const button = $('account-form').querySelector('[type=submit]');
  button.disabled = true; busy = true; say('account-status', t('جارٍ الحفظ…'));
  try {
    const key = await passwordKey(me.name, password);
    await server('POST', '/password', {current: await passwordKey(me.name, $('old-pass').value), key});
    if (renewal) renewal.key = key;
    $('account-form').reset();
    say('account-status', t('تغيّرت كلمة السر، وخرجت أجهزتك الأخرى.'), 'good');
  } catch (error) { say('account-status', error.code === 'password' ? t('كلمة السر الحالية غير صحيحة.') : explain(error), 'bad'); }
  busy = false; button.disabled = false;
});

/* ---------- users ---------- */
function rightBoxes(rights, onchange) {
  return el('div', {className: 'rights'}, ...Object.entries(RIGHTS).map(([value, label]) => {
    const box = el('input', {type: 'checkbox', value, checked: rights.includes(value)});
    if (onchange) box.addEventListener('change', onchange);
    return el('label', {}, box, el('span', {textContent: t(label)}));
  }));
}
const chosen = node => [...node.querySelectorAll('.rights input:checked')].map(box => box.value);
const ACTIONS = {
  ads: () => t('نشر تعديلات الشريط'), apps: () => t('نشر تعديلات المتجر'), upload: d => t('رفع الملف {0}', d), official: d => t('جعل {0} النسخة الرسمية', d),
  'user-add': d => t('أضاف المستخدم {0}', d), 'user-edit': d => t('عدّل صلاحيات {0}', d), 'user-password': d => t('غيّر كلمة سر {0}', d), 'user-delete': d => t('حذف المستخدم {0}', d),
  transfer: d => t('نقل ملكية اللوحة إلى {0}', d), 'transfer-leave': d => t('سلّم اللوحة إلى {0} وغادرها', d),
  password: () => t('غيّر كلمة سره'), link: () => t('ربط اللوحة بـ GitHub')
};
async function userAction(task, done) {
  if (busy) return;
  busy = true; say('user-status', t('جارٍ الحفظ…'));
  let result = [done, 'good'];
  try { await task(); } catch (error) { result = [explain(error), 'bad']; }
  busy = false;
  if (session) { await loadUsers(); say('user-status', ...result); }
}
/* ---------- handing the dashboard to someone else ---------- */
function openTransfer() {
  const others = people.filter(user => !user.owner && user.enabled);
  $('transfer-form').reset();
  $('transfer-to').replaceChildren(...others.map(user => el('option', {value: user.name, textContent: user.name})));
  for (const id of ['transfer-form', 'transfer-text']) $(id).hidden = !others.length;
  say('transfer-status', others.length ? '' : t('أضف المالك الجديد مستخدمًا أولًا، ثم انقل إليه اللوحة.'));
  $('transfer').showModal();
}
$('transfer-close').addEventListener('click', () => $('transfer').close());
$('transfer-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (busy) return;
  const name = $('transfer-to').value, leave = $('transfer-form').elements.after.value === 'leave';
  if (!confirm(leave ? t('سيصبح {0} صاحب اللوحة، ويُحذف حسابك منها الآن. هل أنت متأكد؟', name) : t('سيصبح {0} صاحب اللوحة، ويستطيع بعدها تغيير صلاحياتك أو حذفك. هل أنت متأكد؟', name))) return;
  const button = $('transfer-form').querySelector('[type=submit]');
  busy = button.disabled = true; say('transfer-status', t('جارٍ الحفظ…'));
  try {
    await server('POST', '/transfer', {name, leave, current: await passwordKey(me.name, $('transfer-pass').value)});
    renewal = null; busy = false;
    $('transfer').close();
    if (leave) { session = null; lock(t('سلّمت اللوحة إلى {0}، وحُذف حسابك منها.', name)); }
    else {
      page = 'account';
      await enter({session, user: (await server('GET', '/me')).user});
      say('account-status', t('{0} هو صاحب اللوحة الآن، وأنت مستخدم عادي.', name), 'good');
    }
  } catch (error) { say('transfer-status', error.code === 'password' ? t('كلمة السر الحالية غير صحيحة.') : explain(error), 'bad'); }
  busy = button.disabled = false;
});
let people = [];
async function loadUsers() {
  if (!$('user-list').childElementCount) say('user-status', t('جارٍ التحميل…'));
  try {
    const {users, log, expires} = await server('GET', '/users');
    people = users;
    $('user-list').replaceChildren(...users.map(userCard));
    $('log').replaceChildren(...log.map(entry => el('li', {}, el('span', {}, el('b', {}, el('bdi', {textContent: entry.user})), ' ', (ACTIONS[entry.action] || (() => entry.action))('\u2068' + entry.detail + '\u2069')), el('small', {textContent: when(entry.time)}))));
    const days = expires ? Math.ceil((new Date(expires.replace(' UTC', 'Z').replace(' ', 'T')) - Date.now()) / 86400000) : NaN;
    $('expiry').hidden = !(days <= 30);
    $('expiry').firstElementChild.textContent = days > 0 ? t('الربط مع GitHub ينتهي بعد {0} يومًا.', days) : '';
    say('user-status', '');
  } catch (error) { say('user-status', explain(error), 'bad'); }
}
function userCard(user) {
  const seen = el('small', {textContent: user.seen ? t('آخر دخول: {0}', when(user.seen)) : t('لم يدخل بعد')});
  const head = el('span', {className: 'person state'}, el('b', {dir: 'auto', textContent: user.name}), seen);
  if (user.owner) {
    const card = el('article', {}, el('div', {className: 'row'}, head, el('span', {className: 'state live', textContent: t('صاحب اللوحة')})));
    card.style.setProperty('--c', 'var(--signal)');
    card.append(el('div', {className: 'row'}, el('button', {type: 'button', className: 'outline', textContent: t('نقل ملكية اللوحة'), onclick: openTransfer})));
    return card;
  }
  const on = el('input', {type: 'checkbox', checked: user.enabled}), path = '/users/' + encodeURIComponent(user.name);
  on.setAttribute('aria-label', t('تفعيل {0}', user.name));
  const card = el('article', {className: user.enabled ? '' : 'off'});
  const save = done => userAction(() => server('PUT', path, {rights: chosen(card), enabled: on.checked}), done);
  on.addEventListener('change', () => save(on.checked ? t('فُعّل حساب {0}.', user.name) : t('أُوقف حساب {0} وخرج من كل أجهزته.', user.name)));
  card.append(
    el('div', {className: 'row'}, on, head),
    el('fieldset', {}, el('legend', {textContent: t('يستطيع تعديل')}), rightBoxes(user.rights, () => save(t('تغيّرت صلاحيات {0}.', user.name)))),
    el('div', {className: 'row'},
      el('button', {type: 'button', textContent: t('كلمة سر جديدة'), onclick: () => {
        if (!confirm(t('ستتوقف كلمة سر {0} الحالية وتظهر لك كلمة جديدة لترسلها له. هل تتابع؟', user.name))) return;
        const password = strongPassword();
        userAction(async () => {
          await server('PUT', path, {rights: chosen(card), enabled: on.checked, key: await passwordKey(user.name, password)});
          showLogin(user.name, password);
        }, t('تغيّرت كلمة سر {0}.', user.name));
      }}),
      el('button', {type: 'button', className: 'danger', textContent: t('حذف'), onclick: () => {
        if (confirm(t('سيُحذف {0} ولن يستطيع الدخول. هل تتابع؟', user.name))) userAction(() => server('DELETE', path), t('حُذف {0}.', user.name));
      }})));
  return card;
}
// Shown once: the server keeps no readable copy of a password.
function showLogin(name, password) {
  $('login-text').textContent = t('لوحة Electro-Sat\n{0}\nاسم المستخدم: {1}\nكلمة السر: {2}', location.origin + location.pathname, name, password);
  $('new-login').hidden = false;
  $('copy-login').textContent = t('نسخ');
  $('new-login').scrollIntoView({block: 'nearest'});
}
$('copy-login').addEventListener('click', async () => {
  try { await navigator.clipboard.writeText($('login-text').textContent); $('copy-login').textContent = t('نُسخ'); }
  catch (_) { getSelection().selectAllChildren($('login-text')); }
});
$('hide-login').addEventListener('click', () => { $('new-login').hidden = true; $('login-text').textContent = ''; });
const drawNewRights = rights => { $('add-rights').querySelector('.rights')?.remove(); $('add-rights').append(rightBoxes(rights)); };
drawNewRights(['ads']);
translatePage();
for (const picker of document.querySelectorAll('.language')) picker.addEventListener('change', () => {
  language = picker.value;
  try { localStorage.setItem('language', language); } catch (_) { /* it lasts until the page closes */ }
  translatePage();
  drawNewRights(chosen($('add-user')));
  showPassword($('password').type === 'text');
  $('copy-login').textContent = t('نسخ');
  for (const id of ['gate-status', 'user-status', 'account-status', 'version-status']) say(id, '');
  if (!session) return;
  announce('');
  render(); openPage(page);
});
$('suggest').addEventListener('click', () => { $('add-pass').value = strongPassword(); });
$('add-user').addEventListener('submit', event => {
  event.preventDefault();
  const name = $('add-name').value.trim(), password = $('add-pass').value, rights = chosen($('add-user')), issue = weak(name, password) || (rights.length ? '' : t('اختر قسمًا واحدًا على الأقل.'));
  if (issue) { say('user-status', issue, 'bad'); return; }
  userAction(async () => {
    await server('POST', '/users', {name, rights, key: await passwordKey(name, password)});
    showLogin(name, password);
    $('add-name').value = $('add-pass').value = '';
  }, t('أُضيف {0}. أرسل له بيانات الدخول.', name));
});
$('renew').addEventListener('click', () => showGate(t('أنشئ رمزًا جديدًا والصقه هنا. لا يتغيّر شيء آخر.'), '', 'setup'));
function showPassword(show) {
  $('password').type = show ? 'text' : 'password';
  $('reveal').textContent = show ? t('إخفاء كلمة السر') : t('إظهار كلمة السر');
  $('reveal').setAttribute('aria-pressed', show);
}
$('reveal').addEventListener('click', () => showPassword($('password').type === 'password'));
$('lock').addEventListener('click', () => lock());
$('publish').addEventListener('click', async () => {
  const keys = changed();
  if (busy || !keys.length) return;
  for (const key of keys) {
    const issue = problem(key);
    if (issue) { if (page !== key) openPage(key); announce(issue, 'bad'); return; }
  }
  busy = true; announce(t('جارٍ النشر…'));
  let result = [t('نُشر. يصل إلى الأجهزة خلال ثوانٍ.'), 'good'];
  try {
    for (const key of keys) {
      const doc = docs[key], body = pretty(codecs[key].write(doc.draft));
      doc.sha = (await server('PUT', '/file/' + key, {sha: doc.sha, data: JSON.parse(body)})).sha; doc.saved = body;
    }
  } catch (error) { result = [explain(error), 'bad']; }
  busy = false; announce(...result);
});
async function reloadAll() {
  busy = true; announce(t('جارٍ التحميل…'));
  let failure = '';
  try { for (const key of Object.keys(FILES)) if (allowed(key)) await load(key); lastLoad = Date.now(); render(); } catch (error) { failure = explain(error); }
  busy = false; announce(failure, 'bad');
}
$('discard').addEventListener('click', () => {
  if (confirm(t('ستُحذف تعديلاتك غير المنشورة وتُحمّل آخر نسخة منشورة. هل تتابع؟'))) reloadAll();
});
// Coming back to an open page shows what another device published meanwhile.
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && session && !busy && !changed().length && Date.now() - lastLoad > 60000) reloadAll();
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
  if (session && !$('app').hidden && !busy && Date.now() - lastUse > LOCK_AFTER) lock(t('قُفلت اللوحة لعدم الاستخدام. تعديلاتك ما زالت هنا.'));
}, 10000);
window.addEventListener('beforeunload', event => { if (busy || changed().length) event.preventDefault(); });

$('token-link').href = 'https://github.com/settings/personal-access-tokens/new?' + new URLSearchParams({
  name: 'Electro-Sat Dashboard', description: 'Edit announcements and apps for ' + REPO, target_name: OWNER, expires_in: '366', contents: 'write'
});
(async () => {
  try {
    const {linked} = await server('GET', '/status');
    if (!linked) {
      const response = await fetch(`https://raw.githubusercontent.com/${OWNER}/${REPO}/main/login.json?time=${Date.now()}`, {cache: 'no-store', credentials: 'omit'});
      if (response.ok) oldLogin = await response.json();
    }
    showGate('', '', linked || oldLogin ? 'login' : 'setup');
  } catch (error) { showGate(explain(error), 'bad'); }
})();
