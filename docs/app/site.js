'use strict';

const $ = selector => document.querySelector(selector);
const all = selector => [...document.querySelectorAll(selector)];
const textNodes = all('[data-text]');
const ariaNodes = all('[data-label]');
const description = $('meta[name="description"]');
const zh = {
  title: document.title,
  description: description.content,
  ...Object.fromEntries(textNodes.map(el => [el.dataset.text, el.textContent])),
  ...Object.fromEntries(ariaNodes.map(el => [el.dataset.label, el.getAttribute('aria-label')])),
  play: '自動播放', pause: '暫停播放',
  good: '姿勢良好', warning: '留意姿勢', alert: '請調整姿勢',
  neutral: '目前角度與距離都在提醒門檻內。',
  adjustHead: '抬起頭，試著回到校準時的坐姿。',
  adjustDistance: '把螢幕移遠一點，再看看距離有沒有變化。',
  adjustBoth: '試著坐直，讓眼睛離螢幕遠一點。',
  degrees: '度', cm: '公分'
};
const en = {
  title: 'Head Up | Posture and screen distance reminders',
  description: 'See how Head Up uses the front camera to spot changes in study posture and screen distance. Try a simulated reminder and explore the app.',
  skip: 'Skip to content', brand: 'Angle Zero', navigation: 'Main menu', home: 'Home',
  features: 'Try it', tour: 'App tour', faq: 'FAQ', pilot: 'Beta info',
  banner: 'Upright', good: 'Good posture', tagline: 'AI posture & eye care',
  first: 'Stay focused.', second: '', accent: 'Look up.',
  body: 'Head Up uses the front camera to remind kids when they lean forward for too long or get too close to the screen.',
  try: 'Try it out', demo: 'Watch demo',
  summary: 'App highlights', ai: 'Posture tracking', angleMetric: 'Tilt alert threshold',
  distanceMetric: 'Distance reminder', days: 'days', report: 'Posture trends',
  trial: 'When will it remind me?',
  trialBody: 'Change the angle or distance to see the feedback. This simulation never turns on your camera.',
  tilt: 'Forward tilt', distance: 'Screen distance', lean: 'Lean forward', near: 'Move closer', reset: 'Reset',
  note: 'The Android beta shows a reminder at 15° of tilt or below 35 cm. At 25° or below 25 cm the reminder turns red. These thresholds are for demonstration only.',
  appTitle: 'Build a habit together', appBody: 'Swipe or switch between real app screens, from the first calibration to your weekly report.',
  topic1: 'Scan', topic2: 'Reports', topic3: 'Missions', topic4: 'Shop',
  groups: 'App features', screens: 'App screens', prev: 'Previous screen', next: 'Next screen', zoom: 'Enlarge screen',
  close: 'Close demo', play: 'Play slideshow', pause: 'Pause slideshow',
  q1: 'How do I set up the camera?',
  a1: 'Open Scan in the app. Set the device on a steady surface with your face and shoulders in view. Sit upright and tap Calibrate. Recalibrate if you change seats or move the device.',
  q2: 'Will I get an alert every time I look down to write?',
  a2: 'Head Up smooths out brief changes in angle. Looking down for a moment usually won’t trigger a sustained alert. If you keep leaning forward, the app shows a red border and can vibrate if enabled.',
  q3: 'What can parents see?',
  a3: 'Open Stats on the device your child uses. Review today’s good posture percentage, alerts over the last seven days and progress on daily challenges together.',
  q4: 'What affects screen distance estimates?',
  a4: 'Head Up estimates distance from how wide your shoulders appear compared to calibration. Dim lighting, hidden shoulders or a change in camera position can affect the estimate. Adjust the lighting and camera, then recalibrate.',
  q5: 'Where can I download Head Up?',
  a5: 'Head Up is in internal testing. Public downloads are closed. If you’re a tester, please use the channel provided by the team.',
  pilotTitle: 'Head Up is in closed beta',
  pilotBody: 'We’re calibrating posture tracking across devices. While we test, try a posture reminder in your browser.',
  back: 'Back to top', disclaimer: 'Head Up offers everyday posture and eye care reminders. It cannot replace a medical diagnosis.',
  warning: 'Check your posture', alert: 'Time to adjust',
  neutral: 'Your angle and screen distance are within the reminder thresholds.',
  adjustHead: 'Raise your head and return to your starting position.',
  adjustDistance: 'Move the screen a little farther away.',
  adjustBoth: 'Sit upright and move the screen a little farther away.',
  degrees: ' degrees', cm: ' centimeters'
};
const slides = [
  {
    file: 'scan', topic: 0,
    zh: ['姿勢掃描', '讓臉部和雙肩入鏡，坐好後按下校準，記住起始坐姿。'],
    en: ['Posture scan', 'Keep your face and shoulders in view, sit upright and tap Calibrate to set your starting position.']
  },
  {
    file: 'scan-results', topic: 0,
    zh: ['掃描結果', '一起看頭部前傾、頸部角度、肩膀平衡和螢幕距離，就知道從哪裡調整。'],
    en: ['Scan results', 'Check head tilt, neck angle, shoulder balance and screen distance to see what to adjust.']
  },
  {
    file: 'stats', topic: 1,
    zh: ['一週姿勢趨勢', '和孩子一起看今天的好姿勢比例，再對照近七天的提醒次數。'],
    en: ['Weekly trends', 'Compare today’s good posture percentage with the number of alerts over the past seven days.']
  },
  {
    file: 'stats-alert', topic: 1,
    zh: ['紅框提醒', '姿勢持續偏離時，畫面邊緣亮起紅框，提醒孩子抬頭坐好。'],
    en: ['On-screen alerts', 'When a child keeps leaning forward, a red border prompts them to sit upright again.']
  },
  {
    file: 'challenge-blue', topic: 2,
    zh: ['視力龍陪你練習', '維持好姿勢、記錄護眼休息，陪 Little Blue 一起完成每天的挑戰。'],
    en: ['Meet Little Blue', 'Keep good posture and log screen breaks to complete daily missions with your Vision Dragon.']
  },
  {
    file: 'challenge-rest', topic: 2,
    zh: ['休息一下', '看到視力龍變紅，就和牠一起放下螢幕，休息後再回來記錄。'],
    en: ['Take a break', 'When your dragon turns red, step away from the screen together and log your break when you return.']
  },
  {
    file: 'shop', topic: 3,
    zh: ['健康積分商店', '完成任務累積積分，幫視力龍換上新造型，或挑選喜歡的背景。'],
    en: ['Points shop', 'Use points from completed missions to pick a new look for your dragon or change the background.']
  }
];

let english = false;
let copy = zh;
const langKey = 'headup-site-language';
const menuButton = $('#menu-button');
function menu(open) {
  menuButton.setAttribute('aria-expanded', String(open));
  $('#menu').classList.toggle('open', open);
}
menuButton.addEventListener('click', () => menu(menuButton.getAttribute('aria-expanded') !== 'true'));
document.addEventListener('click', event => {
  if (!menuButton.contains(event.target)) menu(false);
});
document.addEventListener('focusin', event => {
  if (!$('header').contains(event.target)) menu(false);
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && $('#menu').classList.contains('open')) {
    menu(false);
    menuButton.focus();
  }
});
const links = all('#menu a');
const sections = links.map(link => $(link.hash));
function updateNavigation() {
  const line = $('header').offsetHeight + 90;
  const index = sections.reduce((active, section, i) => section.getBoundingClientRect().top <= line ? i : active, 0);
  links.forEach((link, i) => {
    if (i === index) link.setAttribute('aria-current', 'location');
    else link.removeAttribute('aria-current');
  });
}
window.addEventListener('scroll', updateNavigation, {passive: true});
window.addEventListener('resize', () => { menu(false); updateNavigation(); });

// The interactive example isolates tilt and distance. No camera or motion data is read.
const tilt = $('#tilt');
const distance = $('#distance');
function simulate() {
  const angle = Number(tilt.value);
  const cm = Number(distance.value);
  const badAngle = angle >= 15;
  const close = cm < 35;
  const state = angle >= 25 || cm < 25 ? 'alert' : badAngle || close ? 'warn' : 'good';
  $('#simulator').dataset.state = state;
  $('#state-text').textContent = state === 'alert' ? copy.alert : state === 'warn' ? copy.warning : copy.good;
  $('#hint').textContent = badAngle && close ? copy.adjustBoth : badAngle ? copy.adjustHead : close ? copy.adjustDistance : copy.neutral;
  for (const input of [tilt, distance]) {
    const fraction = (input.value - input.min) / (input.max - input.min);
    input.style.setProperty('--pct', (fraction * 100) + '%');
  }
  tilt.setAttribute('aria-valuetext', angle + copy.degrees);
  distance.setAttribute('aria-valuetext', cm + copy.cm);
  $('#tilt-value').textContent = $('#sim-angle').textContent = angle + '°';
  $('#distance-value').textContent = $('#sim-distance').textContent = cm + ' cm';

  // Rotate around the shoulder, then anchor the screen and sight line to the eye.
  const rad = angle * Math.PI / 180;
  const s = Math.sin(rad), c = Math.cos(rad);
  const eyeX = 454 - 40*c - 96*s, eyeY = 210 + 40*s - 96*c;
  const earX = 454 - 96*s, earY = 210 - 96*c;
  const endX = eyeX - 3.85*cm;
  // Join the rotated jaw and nape to the stationary shoulders and forearm.
  const jaw = (454 - 25*c - 51*s) + ' ' + (210 + 25*s - 51*c);
  const nape = (454 + 31*c - 63*s) + ' ' + (210 - 31*s - 63*c);
  $('#torso').setAttribute('d', 'M' + jaw +
    'L417 192Q403 195 393 218L373 253H308Q291 253 279 270L288 279H383Q405 279 417 262V325H525V244Q525 201 485 186L' + nape);
  $('#person').setAttribute('transform', 'rotate(' + (-angle) + ' 454 210)');
  $('#screen').setAttribute('transform', 'translate(' + endX + ' 0)');
  $('#sight').setAttribute('d', 'M' + eyeX + ' ' + eyeY + 'L' + endX + ' 174');
  $('#spine').setAttribute('d', 'M' + earX + ' ' + earY + 'L454 210');
  $('#arc').setAttribute('d', 'M454 152 A58 58 0 0 0 ' + (454 - 58*s) + ' ' + (210 - 58*c));
  $('#ear').setAttribute('cx', earX);
  $('#ear').setAttribute('cy', earY);
  $('#sim-distance').setAttribute('x', Math.min((endX + eyeX)/2, eyeX - 47));
  $('#sim-distance').setAttribute('y', Math.min(eyeY, 174) - 18);
}
function preset(angle, cm) {
  tilt.value = angle;
  distance.value = cm;
  simulate();
}
tilt.addEventListener('input', simulate);
distance.addEventListener('input', simulate);
$('#lean').addEventListener('click', () => preset(32, 45));
$('#near').addEventListener('click', () => preset(12, 23));
$('#reset').addEventListener('click', () => preset(12, 45));

// Both the inline tour and full-size viewer share one current slide.
const dialog = $('#walkthrough');
const tour = $('#gallery');
const topics = all('.topics button');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
let current = 0;
const viewerImage = dialog.querySelector('img');
const nextImage = new Image();
nextImage.fetchPriority = 'low';
let playing = false;
let timer;

function screenshot(slide) {
  return 'assets/demo-' + slide.file + (english ? '-en' : '') + '.webp';
}

// Time a slide from the completed image, even on a slow connection.
function scheduleAdvance() {
  clearTimeout(timer);
  if (!playing || !dialog.open || !viewerImage.complete || !viewerImage.naturalWidth) return;
  timer = setTimeout(() => {
    if (current === slides.length - 1) setPlaying(false);
    else show(current + 1);
  }, 5500);
}
function setPlaying(play) {
  playing = play && dialog.open;
  $('#playback use').setAttribute('href', playing ? '#pause' : '#play');
  $('#playback').setAttribute('aria-label', playing ? copy.pause : copy.play);
  dialog.querySelector('.caption').setAttribute('aria-live', playing ? 'off' : 'polite');
  scheduleAdvance();
}
function prepareNext() {
  if (current + 1 >= slides.length || navigator.connection?.saveData) return;
  const src = screenshot(slides[current + 1]);
  if (nextImage.getAttribute('src') !== src) nextImage.src = src;
}
function show(index) {
  current = (index + slides.length) % slides.length;
  const slide = slides[current];
  const [title, caption] = english ? slide.en : slide.zh;
  const src = screenshot(slide);
  for (const area of [tour, dialog]) {
    if (area === dialog && !dialog.open) continue;
    const img = area.querySelector('img');
    if (img.getAttribute('src') !== src) {
      img.setAttribute('aria-busy', 'true');
      img.src = src;
    }
    img.alt = 'Head Up · ' + title;
    area.querySelector('.phone').classList.toggle('detail', slide.file === 'scan-results');
    area.querySelector('.slide-title').textContent = title;
    area.querySelector('.slide-copy').textContent = caption;
    area.querySelectorAll('.dots button').forEach((dot, i) => {
      dot.setAttribute('aria-label', (i + 1) + ' · ' + (english ? slides[i].en[0] : slides[i].zh[0]));
      if (current === i) dot.setAttribute('aria-current', 'true');
      else dot.removeAttribute('aria-current');
    });
  }
  if (playing) scheduleAdvance();
  $('#count').textContent = (current + 1) + ' / ' + slides.length;
  topics.forEach((topic, i) => topic.setAttribute('aria-pressed', String(slide.topic === i)));
}
function choose(index) {
  setPlaying(false);
  show(index);
}
function openTour(index, autoplay) {
  dialog.showModal();
  show(index);
  setPlaying(autoplay && !reducedMotion.matches);
}
topics.forEach((topic, i) => topic.addEventListener('click', () => choose(slides.findIndex(s => s.topic === i))));
for (const area of [tour, dialog]) {
  const img = area.querySelector('img');
  img.addEventListener('load', () => {
    img.removeAttribute('aria-busy');
    if (dialog.open === (area === dialog)) prepareNext();
    if (area === dialog) scheduleAdvance();
  });
  img.addEventListener('error', () => {
    // Keep the original PNGs available if a WebP request fails.
    if (img.src.endsWith('.webp')) {
      img.src = img.src.slice(0, -5) + '.png';
    } else {
      img.removeAttribute('aria-busy');
      if (area === dialog) setPlaying(false);
    }
  });
  area.querySelector('.prev').addEventListener('click', () => choose(current - 1));
  area.querySelector('.next').addEventListener('click', () => choose(current + 1));
  slides.forEach((slide, i) => {
    const dot = document.createElement('button');
    dot.type = 'button';
    dot.addEventListener('click', () => choose(i));
    area.querySelector('.dots').append(dot);
  });
  area.addEventListener('keydown', event => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    choose(current + (event.key === 'ArrowRight' ? 1 : -1));
  });
  const phone = area.querySelector('.phone');
  let origin;
  phone.addEventListener('touchstart', event => {
    origin = event.touches.length === 1 ? event.touches[0] : null;
  }, {passive:true});
  phone.addEventListener('touchend', event => {
    if (!origin) return;
    const touch = event.changedTouches[0];
    const dx = touch.clientX - origin.clientX, dy = touch.clientY - origin.clientY;
    if (Math.abs(dx) > 35 && Math.abs(dx) > Math.abs(dy)) {
      if (event.cancelable) event.preventDefault();
      choose(current + (dx < 0 ? 1 : -1));
    }
    origin = null;
  });
}
$('#show-demo').addEventListener('click', () => openTour(0, true));
$('#gallery .phone').addEventListener('click', () => openTour(current, false));
$('#playback').addEventListener('click', () => {
  if (!playing && current === slides.length - 1) show(0);
  setPlaying(!playing);
});
$('.dismiss').addEventListener('click', () => dialog.close());
dialog.addEventListener('click', event => {
  if (event.target === dialog) dialog.close();
});
dialog.addEventListener('close', () => setPlaying(false));
document.addEventListener('visibilitychange', () => { if (document.hidden) setPlaying(false); });

function language(lang) {
  english = lang === 'en';
  copy = english ? en : zh;
  document.documentElement.lang = lang;
  document.title = copy.title;
  description.content = copy.description;
  textNodes.forEach(el => { el.textContent = copy[el.dataset.text]; });
  ariaNodes.forEach(el => { el.setAttribute('aria-label', copy[el.dataset.label]); });
  $('#language span').textContent = english ? '繁中' : 'EN';
  $('#language span').lang = english ? 'zh-Hant' : 'en';
  $('#language').setAttribute('aria-label', english ? '切換至繁體中文' : 'Switch to English');
  simulate();
  show(current);
  setPlaying(false);
  updateNavigation();
}

$('#language').addEventListener('click', () => {
  const lang = english ? 'zh-Hant' : 'en';
  language(lang);
  try { localStorage.setItem(langKey, lang); } catch { /* Storage is optional. */ }
});
let initial;
try { initial = localStorage.getItem(langKey); } catch { /* Private browsing or local file. */ }
if (initial !== 'zh-Hant' && initial !== 'en') initial = /^en\b/i.test(navigator.language) ? 'en' : 'zh-Hant';
language(initial);
