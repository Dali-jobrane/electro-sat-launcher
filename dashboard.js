'use strict';
// The page of the dashboard. Everything goes through server/worker.js, which holds the GitHub token and
// checks each request against the signed-in user's rights. Hiding a section here is only for tidiness.
if (['dali-jobrane.github.io', 'm-jobrane.site'].includes(location.hostname)) { location.replace('https://electro-sat-panel.pages.dev/'); throw new Error('The dashboard has moved'); }
if (window.top !== window.self) { document.documentElement.remove(); throw new Error('Framing is not allowed'); }

const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const SERVER = 'https://electro-sat-dashboard.asg-estca.workers.dev';
const KEY_ROUNDS = 600000;
const MIN_PASSWORD = 12;
const MAX_UPLOAD = 30 * 1024 * 1024;
const MAX_ITEMS = 10;
const COLORS = {gold: ['ذهبي', '#ffc45a'], red: ['أحمر', '#ff7a6b'], green: ['أخضر', '#6fdc97'], blue: ['أزرق', '#7dbbff']};
const SIZES = {small: [24, 13, 'صغير'], medium: [32, 16, 'متوسط'], large: [42, 20, 'كبير']};
const SPEEDS = {slow: [45, 'بطيئة'], normal: [70, 'عادية'], fast: [110, 'سريعة']};
const FILES = {ads: 'announcements.json', apps: 'catalog.json', contact: 'contact.json'};
const RIGHTS = {ads: 'الشريط', apps: 'المتجر', versions: 'النسخ'};
const PAGES = ['ads', 'apps', 'contact', 'versions', 'users', 'account'];
const OWNER_PAGES = ['contact', 'users'];
// The same list, icons and rules as Contact.java. "base" turns an account name into its link.
const CONTACTS = {
  whatsapp: {name: 'واتساب', number: true, icon: 'M4.5,19.5l1.1,-3.6a8,8 0,1 1,2.9 2.7z'},
  phone: {name: 'هاتف', number: true, icon: 'M6.5,3.5h3l1.5,4.5l-2.2,1.6a12,12 0,0 0,5.6 5.6l1.6,-2.2l4.5,1.5v3a2,2 0,0 1,-2 2a15.5,15.5 0,0 1,-14 -14a2,2 0,0 1,2 -2z'},
  facebook: {name: 'فيسبوك', base: 'https://facebook.com/', hosts: /(^|\.)(facebook\.com|fb\.com|fb\.me|m\.me)$/, icon: 'M9,11a3.5,3.5 0,1 0,0 -7a3.5,3.5 0,0 0,0 7z M2.5,20a6.5,6.5 0,0 1,13 0 M16,4.3a3.5,3.5 0,0 1,0 6.4 M18.3,14.5a6.5,6.5 0,0 1,3.2 5.5'},
  instagram: {name: 'إنستغرام', base: 'https://instagram.com/', hosts: /(^|\.)(instagram\.com|ig\.me)$/, icon: 'M4,8h3.5l1.5,-2.5h6l1.5,2.5h3.5v11h-16z M12,10a3.3,3.3 0,1 1,0 6.6a3.3,3.3 0,1 1,0 -6.6'},
  tiktok: {name: 'تيك توك', base: 'https://tiktok.com/@', hosts: /(^|\.)tiktok\.com$/, icon: 'M9.5,17.5v-12l9,-2v12 M9.5,17.5a2.7,2.7 0,1 1,-5.4 0a2.7,2.7 0,1 1,5.4 0 M18.5,15.5a2.7,2.7 0,1 1,-5.4 0a2.7,2.7 0,1 1,5.4 0'},
  youtube: {name: 'يوتيوب', base: 'https://youtube.com/@', hosts: /(^|\.)(youtube\.com|youtu\.be)$/, icon: 'M12,3.5a8.5,8.5 0,1 1,0 17a8.5,8.5 0,1 1,0 -17 M10,8.5l5.5,3.5l-5.5,3.5z'},
  telegram: {name: 'تيليغرام', base: 'https://t.me/', hosts: /(^|\.)(t\.me|telegram\.me)$/, icon: 'M20.5,4l-17,7l6,2.5l2.5,6z M9.5,13.5l11,-9.5'},
  website: {name: 'موقع ويب', icon: 'M12,3.5a8.5,8.5 0,1 1,0 17a8.5,8.5 0,1 1,0 -17 M3.5,12h17 M12,3.5c-5,5 -5,12 0,17 M12,3.5c5,5 5,12 0,17'},
  email: {name: 'بريد إلكتروني', icon: 'M3.5,5.5h17v13h-17z M3.5,6.5l8.5,6.5l8.5,-6.5'}
};
const MAX_CONTACTS = 12;

/* ---------- languages: Arabic is written in the code, lang.js holds the other two ---------- */
const LOCALES = {ar: 'ar-TN', fr: 'fr-FR', en: 'en-GB'};
// "auto" follows the phone or computer, as the launcher follows the TV.
const deviceLanguage = () => (navigator.languages || [navigator.language]).map(tag => String(tag).slice(0, 2).toLowerCase()).find(code => LOCALES[code]) || 'en';
let choiceOfLanguage = 'auto';
try { if (LOCALES[localStorage.getItem('dashboard-language')]) choiceOfLanguage = localStorage.getItem('dashboard-language'); } catch (_) { /* storage may be blocked */ }
let language = choiceOfLanguage === 'auto' ? deviceLanguage() : choiceOfLanguage;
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
  for (const picker of document.querySelectorAll('.language')) picker.value = choiceOfLanguage;
}

const $ = id => document.getElementById(id);
const encoder = new TextEncoder();
let session = null, me = null, page = 'ads', busy = false, lastLoad = 0;
let notice = null;     // the result of the last action, shown until the next edit
const docs = {ads: null, apps: null, contact: null};   // each: {draft, saved, sha}

/* ---------- helpers ---------- */
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}
function say(id, text, kind = '') { $(id).textContent = text; $(id).className = 'status ' + kind; }
const pretty = data => JSON.stringify(data, null, 2) + '\n';

/* ---------- signing in ---------- */
const userId = name => name.normalize('NFKC').trim().toLowerCase();
// The server gets this slow hash, never the password itself.
async function passwordKey(name, password) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(password.normalize('NFKC')), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({name: 'PBKDF2', hash: 'SHA-256', salt: encoder.encode('electro-sat-dashboard|' + userId(name)), iterations: KEY_ROUNDS}, base, 256);
  return [...new Uint8Array(bits)].map(b => b.toString(16).padStart(2, '0')).join('');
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
  if (error.code === 'session' && session && !$('app').hidden) setTimeout(() => lock(t('انتهت جلستك أو تغيّر حسابك. ادخل من جديد.')));
  throw error;
}
const REASONS = {
  password: 'اسم المستخدم أو كلمة السر غير صحيحة.',
  disabled: 'هذا الحساب موقوف. اتصل بصاحب اللوحة.',
  wait: 'محاولات كثيرة. انتظر 15 دقيقة ثم حاول من جديد.',
  session: 'انتهت جلستك. ادخل من جديد.',
  right: 'لا تملك صلاحية هذا القسم.',
  link: 'انقطع الربط مع GitHub. على صاحب اللوحة أن يعيده من قسم «المستخدمون».',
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
  if (REASONS[error.code]) return t(REASONS[error.code]);
  if (error.status) return t('حدث خطأ في الخادم ({0}). حاول بعد قليل.', error.status);
  return t('تعذر الاتصال بالخادم. تحقق من الإنترنت ثم أعد المحاولة.');
}

// A part of a file on another site, through the server. Used by icons.js.
async function peek(url, from, to, trail) {
  const response = await fetch(SERVER + '/peek', {method: 'POST', headers: {Authorization: 'Bearer ' + session, 'Content-Type': 'application/json'}, cache: 'no-store', credentials: 'omit', redirect: 'error', body: JSON.stringify({url, from, to, trail})});
  if (!response.ok) throw new ServerError(response.status, (await response.json().catch(() => ({}))).error || '');
  return {bytes: new Uint8Array(await response.arrayBuffer()), url: response.headers.get('X-Url'), total: Number(response.headers.get('X-Total')), trail: response.headers.get('X-Trail') || ''};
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
  },
  contact: {
    read: raw => (Array.isArray(raw.links) ? raw.links : [{type: 'whatsapp', value: '+216 21 073 516', enabled: true}]).filter(c => CONTACTS[c.type]).slice(0, MAX_CONTACTS)
      .map(c => ({type: c.type, label: String(c.label || ''), value: String(c.value || ''), enabled: !!c.enabled})),
    write: list => ({links: list.map(c => ({type: c.type, label: c.label.replace(/\s+/g, ' ').trim(), value: contactValue(c), enabled: c.enabled}))})
  }
};
// People paste a number, an account name or a link with tracking behind it. This is what is published.
function contactValue({type, value}) {
  const kind = CONTACTS[type];
  value = value.replace(/[\u200e\u200f\u202a-\u202e\u2066-\u2069]/g, '').trim();
  if (!value) return '';
  if (kind.number) {
    let number = value.replace(/[٠-٩]/g, d => d.charCodeAt(0) - 0x660).replace(/[().\-\s]+/g, ' ').trim().replace(/^00/, '+');
    const digits = number.replace(/\D/g, '');
    if (/^[0-9 ]+$/.test(number) && (digits.length === 8 || (digits.length === 11 && digits.startsWith('216')))) number = '+216' + digits.slice(-8);   // Tunisia, unless another country is written
    return number.replace(/^\+216 ?(\d\d) ?(\d) ?(\d\d) ?(\d) ?(\d\d)$/, '+216 $1 $2$3 $4$5');
  }
  if (type === 'email') return value.replace(/^mailto:/i, '');
  if (kind.base && /^@?[\w.\-]+$/.test(value) && !kind.hosts.test(value.toLowerCase())) return kind.base + value.replace(/^@/, '');
  if (!/^[a-z][a-z0-9+.\-]*:/i.test(value)) value = 'https://' + value;
  try {
    const url = new URL(value);
    if (kind.base && url.protocol === 'http:') url.protocol = 'https:';
    for (const key of [...url.searchParams.keys()]) if (/^(utm_.*|fbclid|igsh|igshid|mibextid|rdid|share_url|si|_rdc|_rdr|_t|_r|is_from_webapp|sender_device)$/.test(key)) url.searchParams.delete(key);
    return url.href;
  } catch (_) { return value; }
}
function contactProblem(contact) {
  const value = contactValue(contact), {type} = contact, kind = CONTACTS[type];
  if (!value) return contact.enabled ? t('اكتبها أو أخفها.') : '';
  if (kind.number) return /^\+[0-9 ]+$/.test(value) && /^\d{8,15}$/.test(value.replace(/\D/g, '')) && value.length <= 24 ? '' : t('اكتب الرقم كاملًا مع رمز البلد، مثل ‎+216 21 000 000.');
  if (type === 'email') return /^[^\s@/?&]+@[^\s@/?&]+\.[^\s@/?&]+$/.test(value) ? '' : t('عنوان البريد غير مكتمل.');
  const issue = linkProblem(value);
  if (issue) return issue;
  if (kind.base && !kind.hosts.test(new URL(value).hostname)) return t('هذا ليس رابط {0}.', t(kind.name));
  return value.length > 200 ? t('الرابط طويل جدًا. استعمل رابطًا أقصر.') : '';
}
function contactTarget(contact) {
  const value = contactValue(contact);
  if (contact.type === 'whatsapp') return 'https://wa.me/' + value.replace(/\D/g, '');
  if (contact.type === 'phone') return 'tel:' + value.replace(/ /g, '');
  return contact.type === 'email' ? 'mailto:' + value : value;
}
const contactShown = contact => contactValue(contact).replace(/^https:\/\/(www\.)?/, '').replace(/\/$/, '');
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
  if (key === 'contact') {
    for (const contact of docs.contact.draft) {
      const issue = contactProblem(contact);
      if (issue) return `${t(CONTACTS[contact.type].name)}: ${issue}`;
    }
    return '';
  }
  for (const [i, a] of docs.apps.draft.entries()) {
    const link = linkProblem(a.apkUrl) || (a.iconUrl && !isPicture(a.iconUrl) && linkProblem(a.iconUrl));
    const issue = !a.name.trim() ? t('أدخل اسم التطبيق {0}.', i + 1)
      : docs.apps.draft.findIndex(b => b.name.trim() === a.name.trim()) !== i ? t('الاسم «{0}» مكرر.', a.name.trim())
      : link ? `«${a.name.trim()}»: ${link}` : '';
    if (issue) { opened.add(a); return issue; }
  }
  return '';
}

/* ---------- screens ---------- */
function showGate(message = '', kind = '', form = 'login') {
  for (const id of ['history', 'transfer']) if ($(id).open) $(id).close();
  $('app').hidden = true; $('gate').hidden = false;
  for (const id of ['login', 'setup']) $(id).hidden = id !== form;
  $('relink').hidden = form === 'setup';
  $(form).querySelector('input').focus();
  say('gate-status', message, kind);
}
// This browser stays signed in until someone signs out here, or the account is changed or stopped.
const store = (place, key, value) => { try { if (value === undefined) return place().getItem(key); if (value === null) place().removeItem(key); else place().setItem(key, value); } catch (_) { /* storage may be blocked */ } return null; };
const saved = value => store(() => localStorage, 'dashboard-session', value);
const lastPage = value => store(() => sessionStorage, 'dashboard-page', value);
function lock(message = '') {
  if (session) server('POST', '/logout').catch(() => {});
  session = null; page = 'ads'; saved(null); lastPage(null);
  $('user-list').replaceChildren(); $('log').replaceChildren(); $('new-login').hidden = true;
  showGate(message);
}
const usable = key => allowed(key) && (!FILES[key] || !!docs[key]);
const allowed = key => key === 'account' || (OWNER_PAGES.includes(key) ? me.owner : me.rights.includes(key));
function openPage(key) {
  if (!usable(key)) key = PAGES.find(usable);
  page = key; lastPage(key);
  document.querySelectorAll('[data-page]').forEach(b => { b.hidden = !usable(b.dataset.page); if (b.dataset.page === key) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  for (const name of PAGES) $(name).hidden = name !== key;
  $('preview').hidden = !FILES[key];
  document.querySelector('.desk').classList.toggle('solo', !FILES[key]);
  $('tv-home').hidden = key !== 'ads'; $('tv-store').hidden = key !== 'apps'; $('tv-contact').hidden = key !== 'contact';
  if (key === 'versions') loadVersions();
  if (key === 'apps') lookUpAll();
  if (key === 'users') loadUsers();
  refresh(); restartPreview();
}
async function enter(answer) {
  // Someone else's unpublished edits are not shown to the next person who signs in here.
  if (me && me.name !== answer.user.name) for (const key of Object.keys(docs)) docs[key] = null;
  session = answer.session; me = answer.user;
  saved(session);
  try { for (const key of Object.keys(FILES)) if (allowed(key) && !dirty(key)) await load(key); }
  catch (error) { if (!(error.code === 'link' && me.owner)) { session = null; throw error; } page = 'users'; }   // where the owner can mend the link
  for (const key of Object.keys(FILES)) if (!allowed(key)) docs[key] = null;
  lastLoad = Date.now();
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
  else if (waiting.length) say('status', waiting.length > 1 ? t('تعديلات في أكثر من قسم لم تُنشر.') : waiting[0] === 'ads' ? t('تعديلات في الشريط لم تُنشر.') : waiting[0] === 'apps' ? t('تعديلات في المتجر لم تُنشر.') : t('تعديلات في وسائل التواصل لم تُنشر.'));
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
function render() { if (docs.ads) renderAds(); if (docs.apps) renderApps(); if (docs.contact) renderContacts(); restartPreview(); }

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
/* ---------- what an app says about itself: name, version, description and icon, found behind its link (icons.js) ---------- */
// Until "publish", a new icon is kept in the draft as a picture and nothing is written anywhere.
const isPicture = value => value.startsWith('data:image/png;base64,');
const facts = new Map();          // link → what was found, or null while looking
const checked = new Set();        // links whose version was read again since the page was opened
const filled = new WeakMap();     // app → the texts that were written by themselves
const ownPicture = new WeakSet(); // apps whose picture was chosen by hand
const redraw = new WeakMap();
let factQueue = Promise.resolve();
const linkOf = app => directLink(app.apkUrl.trim());
// An icon that came from the link follows the link; one that a person chose stays.
const mayReplace = app => !app.iconUrl || (!ownPicture.has(app) && (isPicture(app.iconUrl) || /\/apps\/icon-\w+\.png$/.test(app.iconUrl)));
// "fresh" is true when the link was just changed. What a person wrote is kept, except the version: it must be
// the one inside the file, or televisions would be offered an update that is not there.
function fillIn(app, found, fresh) {
  const mine = filled.get(app) || {}, before = JSON.stringify(app), first = fresh || !app.version;
  if (found.version || (fresh && app.version === mine.version)) app.version = mine.version = found.version;
  for (const key of ['name', 'description']) {
    if (first && (!app[key].trim() || app[key] === mine[key]) && (found[key] || fresh)) app[key] = mine[key] = found[key];
  }
  if (mayReplace(app) && (fresh ? app.iconUrl !== found.icon : !app.iconUrl && found.icon)) app.iconUrl = found.icon;
  filled.set(app, mine);
  if (JSON.stringify(app) !== before) edited();
}
function lookUp(app, fresh) {
  const link = linkOf(app);
  if (!link || linkProblem(link)) return;
  const quick = !fresh && !!app.version && !!app.iconUrl;
  if (quick && checked.has(link)) return;
  checked.add(link);
  // The list may have been read again in the meantime, so the app is looked up by its link.
  const use = found => {
    for (const one of docs.apps ? docs.apps.draft : []) {
      if (linkOf(one) !== link) continue;
      if (found && (one === app || !one.version)) fillIn(one, found, fresh && one === app);
      redraw.get(one)?.();
    }
  };
  if (!quick && facts.has(link)) { use(facts.get(link)); return; }
  if (!quick) { facts.set(link, null); redraw.get(app)?.(); }
  factQueue = factQueue.then(async () => {
    let found = null;
    try { found = await AppIcon.find(link, peek, quick); } catch (_) { checked.delete(link); }
    if (!quick) { if (found) facts.set(link, found); else facts.delete(link); }
    // A later version replaces the draft's list, but the app in it is the same one.
    if (found && docs.apps && !docs.apps.draft.includes(app)) { const now = docs.apps.draft.find(one => linkOf(one) === link); if (now) fillIn(now, found, false); }
    use(found);
  });
}
const lookUpAll = () => { if (docs.apps) for (const app of docs.apps.draft) lookUp(app, false); };
let pictureFor = null;
function pickPicture(app) { pictureFor = app; $('picture').value = ''; $('picture').click(); }
$('picture').addEventListener('change', async () => {
  const file = $('picture').files[0], app = pictureFor;
  if (!file || !app) return;
  try {
    app.iconUrl = await AppIcon.picture(new Uint8Array(await file.arrayBuffer()));
    ownPicture.add(app); edited(); redraw.get(app)?.();
  } catch (_) { announce(t('لا تصلح هذه الصورة. اختر صورة PNG أو JPG أكبر من 48 نقطة.'), 'bad'); }
});
async function publishIcons() {
  for (const [i, app] of docs.apps.draft.entries()) {
    if (!isPicture(app.iconUrl)) continue;
    const name = `${ownPicture.has(app) ? 'picture' : 'icon'}-${Date.now().toString(36)}${i}.png`;
    app.iconUrl = (await server('POST', '/upload/' + name, app.iconUrl.slice(app.iconUrl.indexOf(',') + 1))).url;
  }
}

function appIcon(app) {
  const box = el('span', {className: 'icon', textContent: ([...app.name.trim()][0] || '?').toUpperCase()});
  if (app.iconUrl && (isPicture(app.iconUrl) || !linkProblem(app.iconUrl))) {
    const image = el('img', {alt: '', referrerPolicy: 'no-referrer', src: directLink(app.iconUrl.trim())});
    image.addEventListener('load', () => box.replaceChildren(image));
  }
  return box;
}
// Each app is one line until its name is pressed. A new app starts open.
const opened = new WeakSet();
function renderApps() {
  const apps = docs.apps.draft, list = $('app-list');
  list.replaceChildren(...apps.map((app, i) => {
    const title = el('b', {dir: 'auto'}), warning = el('span', {className: 'warn'});
    const open = el('a', {textContent: t('جرّب الرابط'), target: '_blank', rel: 'noopener noreferrer'});
    const note = el('small', {className: 'icon-note'}), change = el('button', {type: 'button', className: 'outline', onclick: () => pickPicture(app)});
    let icon = appIcon(app), timer = 0;
    const inputs = {};
    const mark = () => {
      title.textContent = app.name.trim() || t('تطبيق بلا اسم');
      const issue = app.apkUrl.trim() ? linkProblem(app.apkUrl) : '';
      warning.textContent = issue; warning.hidden = !issue;
      open.hidden = !app.apkUrl.trim() || !!issue;
      if (!open.hidden) open.href = app.apkUrl.trim();
      const next = appIcon(app); icon.replaceWith(next); icon = next;
      for (const [key, input] of Object.entries(inputs)) if (input.value !== app[key]) input.value = app[key];
      const link = linkOf(app), found = facts.get(link);
      note.textContent = isPicture(app.iconUrl) ? t('المعلومات جاهزة. اضغط «نشر» لتظهر على التلفاز.') : found === null ? t('جارٍ جلب معلومات التطبيق…') : app.iconUrl ? '' : found ? t('لم أجد أيقونة وراء هذا الرابط. اختر صورة من جهازك.') : '';
      note.hidden = !note.textContent;
      change.textContent = app.iconUrl ? t('غيّر الأيقونة') : t('اختر صورة للأيقونة');
    };
    redraw.set(app, mark);
    const text = (name, key, props = {}, ...extra) => el('label', {}, name, inputs[key] = bind(el('input', props), app, key, mark), ...extra);
    const upload = el('button', {type: 'button', className: 'outline', textContent: t('ارفع APK من هذا الجهاز'), onclick: () => pickFile(app)});
    const link = text(t('رابط التنزيل'), 'apkUrl', {dir: 'ltr', type: 'url', placeholder: 'https://'}, warning);
    link.querySelector('input').addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => lookUp(app, true), 900); });
    const address = el('input', {dir: 'ltr', type: 'url', placeholder: 'https://', value: isPicture(app.iconUrl) ? '' : app.iconUrl});
    address.addEventListener('input', () => { app.iconUrl = address.value; if (address.value) ownPicture.add(app); else ownPicture.delete(app); mark(); edited(); });
    const more = el('div', {className: 'app-more', id: 'app-' + i, hidden: !opened.has(app)},
      text(t('الاسم'), 'name', {maxLength: 80, dir: 'auto'}),
      link,
      note,
      el('div', {className: 'link-tools row'}, upload, change, open),
      el('div', {className: 'fields'},
          text(t('الإصدار'), 'version', {maxLength: 32, dir: 'ltr', placeholder: '1.0.0'}, el('small', {textContent: t('يُقرأ وحده من التطبيق، وعند تغيّره يظهر زر التحديث على الأجهزة.')})),
          text(t('وصف قصير'), 'description', {maxLength: 160, dir: 'auto'}),
          field(t('رابط الأيقونة'), address, el('small', {textContent: t('اختياري. تُجلب الأيقونة وحدها من رابط التنزيل.')}))));
    const head = el('button', {type: 'button', className: 'app-id state', onclick: () => {
      more.hidden = !more.hidden;
      if (more.hidden) opened.delete(app); else opened.add(app);
      head.setAttribute('aria-expanded', String(!more.hidden));
    }}, icon, title);
    head.setAttribute('aria-expanded', String(!more.hidden)); head.setAttribute('aria-controls', more.id);
    mark();
    return el('article', {className: 'app'}, el('div', {className: 'row'}, head, ...tools(apps, i, renderApps, t('التطبيق'))), more);
  }));
  if (!apps.length) list.append(el('p', {className: 'empty', textContent: t('المتجر فارغ. أضف أول تطبيق باسمه ورابطه.')}));
}

function contactIcon(type) {
  const make = tag => document.createElementNS('http://www.w3.org/2000/svg', tag), svg = make('svg'), path = make('path');
  svg.setAttribute('viewBox', '0 0 24 24'); svg.setAttribute('aria-hidden', 'true'); svg.setAttribute('class', 'mark');
  path.setAttribute('d', CONTACTS[type].icon); svg.append(path);
  return svg;
}
function renderContacts() {
  const contacts = docs.contact.draft, list = $('contact-list');
  $('add-contact').disabled = contacts.length >= MAX_CONTACTS;
  list.replaceChildren(...contacts.map((contact, i) => {
    const kind = CONTACTS[contact.type], card = el('article'), state = el('span'), warning = el('span', {className: 'warn'});
    const open = el('a', {target: '_blank', rel: 'noopener noreferrer', textContent: t('جرّبه'), ariaLabel: t('جرّبه') + ': ' + t(kind.name)});
    const mark = () => {
      const issue = contact.value.trim() ? contactProblem(contact) : '', ready = contact.value.trim() && !issue;
      state.textContent = !contact.enabled ? t('مخفي') : ready ? t('يظهر') : t('غير مكتمل');
      state.className = 'state ' + (!contact.enabled ? '' : ready ? 'live' : 'error');
      card.classList.toggle('off', !contact.enabled);
      warning.textContent = issue; warning.hidden = !issue;
      open.hidden = !ready;
      if (ready) open.href = contactTarget(contact);
      $('contact-note').hidden = contacts.some(c => c.enabled);
    };
    const on = el('input', {type: 'checkbox', checked: contact.enabled});
    on.setAttribute('aria-label', t('إظهار {0}', t(kind.name)));
    on.addEventListener('change', () => { contact.enabled = on.checked; mark(); edited(); });
    const type = el('select', {}, ...Object.entries(CONTACTS).map(([key, {name}]) => el('option', {value: key, textContent: t(name), selected: key === contact.type})));
    type.addEventListener('change', () => { contact.type = type.value; renderContacts(); edited(); list.children[i].querySelector('select').focus(); });
    const input = bind(el('input', {dir: 'ltr', maxLength: 300, type: kind.number ? 'tel' : contact.type === 'email' ? 'email' : 'text', autocapitalize: 'none', spellcheck: false,
      placeholder: kind.number ? '+216 21 000 000' : contact.type === 'email' ? 'name@example.com' : kind.base ? '@electrosat' : 'https://'}), contact, 'value', mark);
    // Shows what will really be published, such as the full link of an account name.
    input.addEventListener('change', () => { if (!contactProblem(contact)) { contact.value = input.value = contactValue(contact); edited(); } });
    card.append(
      el('div', {className: 'row'}, on, contactIcon(contact.type), state, ...tools(contacts, i, renderContacts, t('الوسيلة'))),
      el('div', {className: 'fields'},
        field(t('النوع'), type),
        field(kind.number ? t('الرقم') : contact.type === 'email' ? t('العنوان') : kind.base ? t('اسم الحساب أو رابطه') : t('الرابط'), input, warning)),
      field(t('اسم آخر على التلفاز (اختياري)'), bind(el('input', {maxLength: 40, dir: 'auto', placeholder: t(kind.name)}), contact, 'label', mark)),
      open);
    card.style.setProperty('--c', 'var(--signal)');
    mark();
    return card;
  }));
  $('contact-note').hidden = contacts.some(c => c.enabled);
  if (!contacts.length) list.append(el('p', {className: 'empty', textContent: t('لا توجد وسائل تواصل. أضف رقمًا أو حسابًا أو موقعًا.')}));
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
    let found = {name: '', version: '', description: '', icon: ''};
    try { found = {...found, ...await AppIcon.fromFile(file)}; } catch (_) { /* the file is uploaded all the same */ }
    // The description stays: this is most often a newer file of the same app.
    facts.set(app.apkUrl, found); checked.add(app.apkUrl);
    fillIn(app, {...found, description: app.description}, true);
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
  $('history-title').textContent = key === 'ads' ? t('سجل الشريط') : key === 'apps' ? t('سجل المتجر') : t('سجل وسائل التواصل');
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
  if (page === 'contact') { previewContact(); return; }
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
function previewContact() {
  const contacts = docs.contact.draft.filter(c => c.enabled && c.value.trim() && !contactProblem(c));
  $('tv-code').hidden = !contacts.length;
  $('tv-contacts').replaceChildren(...contacts.map(c => el('div', {}, contactIcon(c.type), el('span', {}, el('small', {dir: 'auto', textContent: c.label.trim() || t(CONTACTS[c.type].name)}), el('b', {dir: 'ltr', textContent: contactShown(c)})))));
  $('tv-note').textContent = contacts.length ? t('هكذا تظهر صفحة «تواصل معنا». يفتح الرمز على الهاتف الوسيلة المختارة بالريموت.') : t('كل شيء مخفي، فزر «تواصل معنا» لا يظهر على التلفاز.');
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
    await enter(await server('POST', '/login', {name, key: await passwordKey(name, password)}));
  });
});
$('setup').addEventListener('submit', event => {
  event.preventDefault();
  const secret = $('token').value.trim(), name = $('setup-user').value, password = $('setup-pass').value;
  const issue = !secret.startsWith('github_pat_') ? t('استخدم رمزًا من نوع Fine-grained يبدأ بـ github_pat_ لأنه محصور بمستودع واحد.') : weak(name, password);
  if (issue) { say('gate-status', issue, 'bad'); return; }
  working($('setup'), async () => {
    session = null;
    await enter(await server('POST', '/link', {name, key: await passwordKey(name, password), token: secret}));
  });
});
$('relink').addEventListener('click', () => { showGate(t('إن كنت مستخدمًا أضافك صاحب اللوحة، فاطلب منه كلمة سر جديدة. الخطوات التالية لصاحب اللوحة وحده.'), '', 'setup'); });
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
    await server('POST', '/password', {current: await passwordKey(me.name, $('old-pass').value), key: await passwordKey(me.name, password)});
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
  ads: () => t('نشر تعديلات الشريط'), apps: () => t('نشر تعديلات المتجر'), contact: () => t('نشر وسائل التواصل'), upload: d => t('رفع الملف {0}', d), official: d => t('جعل {0} النسخة الرسمية', d),
  'user-add': d => t('أضاف المستخدم {0}', d), 'user-edit': d => t('عدّل صلاحيات {0}', d), 'user-password': d => t('غيّر كلمة سر {0}', d), 'user-delete': d => t('حذف المستخدم {0}', d),
  transfer: d => t('نقل ملكية اللوحة إلى {0}', d), 'transfer-leave': d => t('سلّم اللوحة إلى {0} وغادرها', d),
  password: () => t('غيّر كلمة سره'), link: () => t('استعاد اللوحة بحساب GitHub'), 'link-app': () => t('ربط اللوحة بـ GitHub ربطًا دائمًا')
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
    busy = false;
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
    const {users, log, lasting} = await server('GET', '/users');
    people = users;
    $('user-list').replaceChildren(...users.map(userCard));
    $('log').replaceChildren(...log.map(entry => el('li', {}, el('span', {}, el('b', {}, el('bdi', {textContent: entry.user})), ' ', (ACTIONS[entry.action] || (() => entry.action))('\u2068' + entry.detail + '\u2069')), el('small', {textContent: when(entry.time)}))));
    $('unlinked').hidden = lasting;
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
for (const button of document.querySelectorAll('.copy-app')) button.addEventListener('click', async () => {
  const link = button.parentElement.querySelector('a').href;
  try { await navigator.clipboard.writeText(link); button.textContent = t('نُسخ'); }
  catch (_) { prompt(t('نسخ الرابط'), link); }
  setTimeout(() => { button.textContent = t('نسخ الرابط'); }, 2500);
});
$('hide-login').addEventListener('click', () => { $('new-login').hidden = true; $('login-text').textContent = ''; });
const drawNewRights = rights => { $('add-rights').querySelector('.rights')?.remove(); $('add-rights').append(rightBoxes(rights)); };
drawNewRights(['ads']);
translatePage();
for (const picker of document.querySelectorAll('.language')) picker.addEventListener('change', () => {
  try { localStorage.setItem('dashboard-language', picker.value); } catch (_) { /* it lasts until the page closes */ }
  switchLanguage(picker.value);
});
window.addEventListener('languagechange', () => { if (choiceOfLanguage === 'auto') switchLanguage('auto'); });
function switchLanguage(to) {
  choiceOfLanguage = to;
  language = to === 'auto' ? deviceLanguage() : to;
  translatePage();
  drawNewRights(chosen($('add-user')));
  showPassword($('password').type === 'text');
  $('copy-login').textContent = t('نسخ');
  for (const button of document.querySelectorAll('.copy-app')) button.textContent = t('نسخ الرابط');
  for (const id of ['gate-status', 'user-status', 'account-status', 'version-status']) say(id, '');
  if (!session) return;
  announce('');
  render(); openPage(page);
}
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
$('make-link').addEventListener('click', async () => {
  try { location.href = (await server('POST', '/app', {})).url; } catch (error) { say('user-status', explain(error), 'bad'); }
});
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
    if (issue) { if (page !== key) openPage(key); if (key === 'apps') renderApps(); announce(issue, 'bad'); return; }
  }
  busy = true; announce(t('جارٍ النشر…'));
  let result = [t('نُشر. يصل إلى الأجهزة خلال ثوانٍ.'), 'good'];
  try {
    for (const key of keys) {
      if (key === 'apps') await publishIcons();
      const doc = docs[key], body = pretty(codecs[key].write(doc.draft));
      doc.sha = (await server('PUT', '/file/' + key, {sha: doc.sha, data: JSON.parse(body)})).sha; doc.saved = body;
    }
  } catch (error) { result = [explain(error), 'bad']; }
  busy = false; if (keys.includes('apps')) renderApps();
  announce(...result);
});
async function reloadAll() {
  busy = true; announce(t('جارٍ التحميل…'));
  let failure = '';
  try { for (const key of Object.keys(FILES)) if (allowed(key)) await load(key); lastLoad = Date.now(); render(); if (page === 'apps') lookUpAll(); } catch (error) { failure = explain(error); }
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
  const app = Object.fromEntries(APP_FIELDS.map(key => [key, '']));
  docs.apps.draft.push(app); opened.add(app);
  renderApps(); edited(); $('app-list').lastElementChild.querySelector('input').focus();
});
$('add-contact').addEventListener('click', () => {
  const list = docs.contact.draft, type = Object.keys(CONTACTS).find(key => !list.some(c => c.type === key)) || 'website';
  list.push({type, label: '', value: '', enabled: true});
  renderContacts(); edited(); $('contact-list').lastElementChild.querySelector('select').focus();
});
document.querySelectorAll('[data-page]').forEach(button => button.addEventListener('click', () => openPage(button.dataset.page)));
tickClock();
setInterval(tickClock, 10000);
window.addEventListener('beforeunload', event => { if (busy || changed().length) event.preventDefault(); });

$('token-link').href = 'https://github.com/settings/personal-access-tokens/new?' + new URLSearchParams({
  name: 'Electro-Sat Dashboard', description: 'Edit announcements and apps for ' + REPO, target_name: OWNER, expires_in: '7', contents: 'write'
});
(async () => {
  try {
    const kept = saved(), before = lastPage();
    if (kept) {
      session = kept;
      const {user} = await server('GET', '/me');
      if (PAGES.includes(before)) page = before;
      await enter({session: kept, user});
      return;
    }
    showGate('', '', (await server('GET', '/status')).linked ? 'login' : 'setup');
  } catch (error) {
    if (error.code === 'session') saved(null);
    session = null;
    showGate(explain(error), 'bad');
  }
})();
