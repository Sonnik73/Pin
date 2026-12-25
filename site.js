'use strict';
const one = selector => document.querySelector(selector);
const all = selector => Array.from(document.querySelectorAll(selector));
const lang = document.documentElement.lang;
const ru = lang === 'ru';
const t = (en, russian) => ru ? russian : en;

// Прямые ссылки работают и без JavaScript. Выбор языка в шапке важнее языка браузера.
let redirecting = false;
try {
  if (ru || new URLSearchParams(location.search).get('lang') === 'en') {
    localStorage.setItem('pin-site-lang', lang);
  } else if ((localStorage.getItem('pin-site-lang') || navigator.language.split('-')[0]) === 'ru') {
    location.replace('ru/' + location.search + location.hash);
    redirecting = true;
  }
} catch { /* Хранилище может быть отключено. */ }

function toggleNav(open) {
  one('.menuBtn').setAttribute('aria-expanded', open);
  one('#nav').classList.toggle('open', open);
}
one('.menuBtn').onclick = () => toggleNav(!one('#nav').classList.contains('open'));
document.addEventListener('click', event => {
  if (!event.target.closest('.menuBtn')) toggleNav(false);
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && one('#nav').classList.contains('open')) {
    toggleNav(false);
    one('.menuBtn').focus();
  }
});
function openInstall() {
  if (location.hash === '#install') one('#install').open = true;
}
one('a[href="#install"]').onclick = () => { one('#install').open = true; };
window.addEventListener('hashchange', openInstall);
openInstall();

// Загружаем только выбранную пару снимков.
const mode = one('.mode');
const themes = all('[data-theme]');
let chosen = one('[data-theme][aria-pressed=true]');
let dark = mode.getAttribute('aria-pressed') === 'true';
const media = new URL('.', one('.screen').src);
function updateTheme() {
  const name = chosen.dataset.theme;
  const night = name === 'teminal' || dark;
  themes.forEach(button => button.setAttribute('aria-pressed', button === chosen));
  mode.disabled = name === 'teminal';
  mode.setAttribute('aria-pressed', night);
  mode.title = mode.disabled ? t('Teminal is always dark','У Teminal всегда тёмный фон')
    : night ? t('Light mode','Светлый режим') : t('Dark mode','Тёмный режим');
  one('.stage').classList.toggle('night', night);
  for (const frame of all('.frame')) {
    const file = name + (night ? '-dark-' : '-light-') + frame.dataset.device + '.webp?v=130';
    frame.querySelector('.screen').src = new URL(file, media).href;
  }
  one('#chosen').textContent = chosen.title;
  one('#shade').textContent = night ? t(', dark', ', тёмная') : t(', light', ', светлая');
}
for (const button of themes) {
  button.onclick = () => { chosen = button; updateTheme(); };
}
mode.onclick = () => { dark = !dark; updateTheme(); };

const viewer = one('#viewer');
function showImage(device) {
  const image = one('.' + device + ' .screen').cloneNode();
  image.removeAttribute('width');
  image.removeAttribute('height');
  one('.large').replaceChildren(image);
  all('[data-view]').forEach(button => button.setAttribute('aria-pressed', device === button.dataset.view));
  if (!viewer.open) viewer.showModal();
}
all('[data-view]').forEach(button => { button.onclick = () => showImage(button.dataset.view); });
all('.frame').forEach(button => { button.onclick = () => showImage(button.dataset.device); });
one('.zoom').onclick = () => showImage(matchMedia('(max-width:740px)').matches ? 'phone' : 'pc');
one('.dismiss').onclick = () => viewer.close();
viewer.onclick = event => { if (event.target === viewer) viewer.close(); };

// Небольшой пример быстрого ввода. Храним только на открытой странице.
const field = one('#quick input');
const rows = one('#rows');
const statusLine = one('#status');
const hint = statusLine.textContent;
const days = [
  ['sunday','воскресенье'], ['monday','понедельник'], ['tuesday','вторник'],
  ['wednesday','среду'], ['thursday','четверг'], ['friday','пятницу'], ['saturday','субботу']
];
function parseEntry(raw) {
  let day = null, time = '';
  const tags = [];
  let title = raw.replace(/(?:^|\s)(#[\p{L}\d_-]+)/gu, (_,tag) => { tags.push(tag); return ' '; });
  title = title.replace(/(?:^|\s)(?:на\s+|во?\s+|on\s+)?(сегодня|послезавтра|завтра|today|tomorrow|понедельник|вторник|среду|четверг|пятницу|субботу|воскресенье|monday|tuesday|wednesday|thursday|friday|saturday|sunday)(?=[\s,]|$)/iu, (_, word) => {
    const name = word.toLowerCase();
    const weekday = days.findIndex(pair => pair.includes(name));
    day = weekday >= 0 ? (weekday + 7 - new Date().getDay()) % 7 || 7
      : ['today', 'сегодня'].includes(name) ? 0 : name === 'послезавтра' ? 2 : 1;
    return ' ';
  });
  title = title.replace(/(?:^|\s)(?:(в|at)\s+)?([01]?\d|2[0-3])(?::([0-5]\d))?(?:\s*(am|pm))?(?=[\s,]|$)/iu, (match, at, h, m, period) => {
    if (!at && !m && !period) return match;
    if (period && (+h < 1 || +h > 12)) return match;
    const hours = period ? +h % 12 + (period.toLowerCase() === 'pm' ? 12 : 0) : +h;
    time = String(hours).padStart(2, '0') + ':' + (m || '00');
    return ' ';
  }).replace(/\s+/g,' ').replace(/^[,\s]+|[,\s]+$/g,'');
  const date = new Date();
  date.setDate(date.getDate() + (day || 0));
  const when = day === null || day === 0 ? t('Today','Сегодня')
    : day === 1 ? t('Tomorrow','Завтра') : date.toLocaleDateString(lang,{weekday:'short',day:'numeric',month:'short'});
  return {title, subtitle: [when, time, tags.join(' ')].filter(Boolean).join(' · ')};
}

function countTasks() {
  const done = rows.querySelectorAll('[aria-pressed=true]').length;
  const total = rows.childElementCount;
  one('#score').textContent = done + ' / ' + total;
  one('.progress').classList.toggle('complete', done === total);
  one('.meter').style.setProperty('--done', 100 * done / total + '%');
  one('.meter').style.setProperty('--count', total);
}
function addTask({title, subtitle}, done = false) {
  const task = document.createElement('button');
  task.type = 'button';
  task.className = 'task';
  task.setAttribute('aria-pressed',done);
  const info = document.createElement('span');
  const text = document.createElement('strong');
  text.textContent = title;
  const description = document.createElement('small');
  description.textContent = subtitle;
  info.append(text,description);
  task.append(info);
  task.onclick = () => {
    task.setAttribute('aria-pressed',task.getAttribute('aria-pressed') !== 'true');
    countTasks();
  };
  rows.prepend(task);
  countTasks();
}
function reset() {
  field.value = '';
  rows.replaceChildren();
  addTask(parseEntry(t('Morning stretch at 7:30','Зарядка в 7:30')), true);
  addTask(parseEntry(t('Buy bread and milk #home','Купить хлеб и молоко #дом')));
  addTask(parseEntry(t('Team call at 11 #work','Созвон с командой в 11 #работа')));
  statusLine.textContent = hint;
}
function submit(value) {
  const entry = parseEntry(value);
  if (!entry.title) {
    statusLine.textContent = t('Please include a task name.','Добавьте название задачи.');
    field.focus();
    return;
  }
  if (rows.childElementCount >= 10) {
    statusLine.textContent = t('10 tasks in this demo. Use ↻ to start again.','В демоверсии до 10 задач. Нажмите ↻, чтобы начать заново.');
    return;
  }
  addTask(entry);
  field.value = '';
  statusLine.textContent = hint;
}
one('#quick').onsubmit = event => { event.preventDefault(); submit(field.value); };
all('.examples button').forEach(button => {
  button.onclick = () => { submit(button.textContent); };
});
one('#reset').onclick = reset;
reset();

// При недоступном API оставляем проверенную версию из HTML.
// Не подставляем произвольные URL из метаданных выпуска.
async function updateDownloads() {
  const res = await fetch('https://api.github.com/repos/Sonnik73/Pin/releases/latest', {
    credentials:'omit', referrerPolicy:'no-referrer', signal: AbortSignal.timeout(6000)
  });
  if (!res.ok) return;
  const release = await res.json();
  if (release.draft || release.prerelease || !/^v\d+\.\d+(?:\.\d+)?$/.test(release.tag_name)) return;
  const version = release.tag_name.slice(1);
  const urls = all('[data-ext]').map(link => {
    const ext = link.dataset.ext;
    const name = 'Pin-' + version + (ext === 'zip' ? '-Portable.zip' : '.' + ext);
    const url = 'https://github.com/Sonnik73/Pin/releases/download/v' + version + '/' + name;
    if (release.assets.some(a => a.name === name && a.browser_download_url === url && a.state === 'uploaded')) return {link, url};
  });
  if (urls.some(item => !item)) return;
  urls.forEach(({link, url}) => { link.href = url; });
  one('[data-version]').textContent = 'Pin ' + version;
}
updateDownloads().catch(() => {});

// Один путь для обоих языков. Считаем визиты именно на эту страницу,
// чтобы события скачивания не попадали в число внизу сайта.
const goatCounter = 'https://pinplanner.goatcounter.com';
const visitPath = '/Pin';

async function showVisits() {
  const res = await fetch(goatCounter + '/counter/' + encodeURIComponent(visitPath) + '.json', {
    credentials: 'omit', referrerPolicy: 'no-referrer', signal: AbortSignal.timeout(6000)
  });
  // До первого визита GoatCounter отдаёт JSON с нулём и статусом 404.
  if (!res.ok && res.status !== 404) return;
  const { count } = await res.json();
  if (res.status === 404 && count !== '0') return;
  // GoatCounter возвращает строку с разделителями тысяч.
  const digits = String(count).replace(/[\s,.'’]/g, '');
  if (!/^\d+$/.test(digits)) return;
  const n = Number(digits);
  if (!Number.isSafeInteger(n)) return;
  const form = new Intl.PluralRules(lang).select(n);
  const label = ru ? ({ one:'визит', few:'визита', many:'визитов' })[form] : n === 1 ? 'visit' : 'visits';
  const counter = one('.visits');
  counter.querySelector('strong').textContent = n.toLocaleString(lang);
  counter.querySelector('span').textContent = label;
  counter.hidden = false;
}

function startAnalytics() {
  if (!goatCounter || redirecting || location.origin !== 'https://sonnik73.github.io' ||
      window.top !== window.self || navigator.doNotTrack === '1' || navigator.globalPrivacyControl) return;
  try { if (localStorage.getItem('skipgc') === 't') return; } catch {}

  // API GoatCounter /count. Не даём стороннему скрипту доступ к полям демо.
  // Из адреса источника берём только домен, без параметров и пути.
  let source = '';
  if (/^https?:\/\//i.test(document.referrer)) {
    const url = new URL(document.referrer);
    if (url.origin !== location.origin) source = url.origin;
  }
  function count(path, title, event = false) {
    const query = new URLSearchParams({ p: path, t: title });
    if (source) query.set('r', source);
    if (event) {
      query.set('e', '1');
      query.set('ns', '1'); // Каждое нажатие, включая повторные.
    }
    if (navigator.webdriver) query.set('b', '153');
    fetch(goatCounter + '/count?' + query, {
      credentials: 'omit', referrerPolicy: 'origin', cache: 'no-store', keepalive: true
    }).catch(() => {});
  }
  function trackDownload(ext, event, title) {
    const record = () => count(event, title, true);
    for (const link of all('.download[data-ext="' + ext + '"]')) {
      link.addEventListener('click', record);
      link.addEventListener('auxclick', e => { if (e.button === 1) record(); });
    }
  }
  trackDownload('apk', 'download-android', 'Download Android APK');
  trackDownload('msi', 'download-windows', 'Download Windows MSI');
  trackDownload('zip', 'download-windows-portable', 'Download Windows Portable ZIP');
  count(visitPath, 'Pin');
  showVisits().catch(() => {}); // При сбое или блокировке оставляем счётчик скрытым.
}
if (document.prerendering) document.addEventListener('prerenderingchange', startAnalytics, { once: true });
else startAnalytics();
