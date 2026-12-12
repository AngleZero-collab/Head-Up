"use strict";

// Keep the complete Traditional Chinese copy in the HTML for first paint.
const english = {
  "skip": "Skip to content",
  "aboutLink": "About",
  "featuresLink": "Features",
  "faqLink": "FAQ",
  "navDownload": "Get the app",
  "menu": "Main menu",
  "example": "Example",
  "tag": "AI posture & eye care",
  "line1": "Heads up.",
  "line2": "See further",
  "lead": "Head Up uses the front camera to spot a tilted head or a screen held too close, gently reminding kids to look up and take a break.",
  "explore": "Explore features",
  "tour": "Watch the tour",
  "scanText": "Real-time posture tracking",
  "angleText": "Head tilt threshold",
  "timeUnit": "sec",
  "timeText": "Until a tilt alert",
  "chartUnit": "days",
  "chartText": "Posture history",
  "story1": "One less reminder.",
  "story2": "A habit of their own.",
  "story": "It starts with a good story. Page by page, your child leans closer. Often, the first time they notice is when someone says, “Sit up.”",
  "mission": "We built Head Up so kids can notice that change themselves. After school, families can look back at the week together and see how often those reminders came up.",
  "neck": "Head tilt & neck strain",
  "eye": "Screen distance & habits",
  "inside": "Explore the app",
  "tab0": "Scan",
  "tab1": "Alerts",
  "tab2": "Trends",
  "tab3": "Rewards",
  "panelTitle0": "How close is the screen?",
  "panelCopy0": "Prop up the phone so the front camera can see the face and both shoulders. The scan shows head tilt, neck angle, shoulder balance and screen distance separately.",
  "panelTitle1": "A moment to readjust.",
  "panelCopy1": "A page turn or a dropped pencil takes just a moment. A red border appears only when head tilt reaches 25° and stays there for three seconds.",
  "panelTitle2": "Which day had the fewest alerts?",
  "panelCopy2": "See time spent in good posture, seven days of reminders and daily tasks together. Kids and parents can compare days and spot changes.",
  "panelTitle3": "Take a break with Little Blue.",
  "panelCopy3": "Kids help Little Blue recharge by completing posture challenges and taking eye breaks. They can also collect points and pick rewards in the shop.",
  "screens": "View full screens",
  "zoom": "Enlarge",
  "faqTitle": "Common questions",
  "question0": "Where should I put the phone?",
  "answer0": "Stand the phone upright in front of your child. Make sure the camera can see their whole face and both shoulders. Start the scan and wait for calibration before reading.",
  "question1": "Why don’t I see an alert when turning a page?",
  "answer1": "Head Up waits for three seconds of sustained tilt before showing the red border. A quick downward movement may trigger a short vibration first.",
  "question2": "Where are posture records kept?",
  "answer2": "The Android demo stores posture records on the phone you use. Open Stats on that phone to review recent trends.",
  "question3": "Can I install it on an iPhone?",
  "answer3": "The download on this page is an Android APK. It cannot be installed on an iPhone. You can still explore the guided tour in your browser.",
  "question4": "Is 25° a medical threshold?",
  "answer4": "25° is the reminder setting in this demo. Camera position, lighting and obstructions can affect estimates. The readings are for habit tracking only.",
  "try": "Try it together.",
  "apk": "Download for Android",
  "release": "View releases and APKs on GitHub",
  "step0": "Download the APK",
  "detail0": "Open this page on an Android phone and use the download button to get the installer from GitHub Releases.",
  "step1": "Check the source and install",
  "detail1": "Open the file. If Android asks for permission to install, verify that the file came from the Head Up project before continuing.",
  "step2": "Start the first scan",
  "detail2": "Open Head Up, continue as a guest or sign in, and allow camera access to calibrate your first scan.",
  "notice": "For education and posture reminders only. This demo cannot diagnose medical conditions. Consult a clinician if you experience discomfort.",
  "close": "Close",
  "prev": "Previous",
  "next": "Next"
};
const slides = [
  {
    "file": "demo-scan",
    "title": [
      "姿勢掃描",
      "Posture scan"
    ],
    "caption": [
      "讓臉部和兩邊肩膀都出現在畫面中，等待校準。",
      "Keep your face and both shoulders in view while the scan calibrates."
    ]
  },
  {
    "file": "demo-scan-results",
    "title": [
      "掃描結果",
      "Scan results"
    ],
    "caption": [
      "分別查看頭部、頸部、肩膀和螢幕距離的估算值。",
      "Check the estimates for your head, neck, shoulders and screen distance."
    ]
  },
  {
    "file": "demo-stats-alert",
    "title": [
      "低頭提醒",
      "Tilt alert"
    ],
    "caption": [
      "畫面出現紅框時，停一下，看看自己是不是越靠越近。",
      "When the red border appears, check whether you’ve moved closer to the screen."
    ]
  },
  {
    "file": "demo-stats",
    "title": [
      "每週紀錄",
      "Weekly trends"
    ],
    "caption": [
      "和孩子一起回顧最近七天的提醒次數。",
      "Review the last seven days of reminders together."
    ]
  },
  {
    "file": "demo-challenge-blue",
    "title": [
      "小龍挑戰",
      "Vision Dragon"
    ],
    "caption": [
      "完成今天的坐姿任務，幫 Little Blue 充電。",
      "Finish today’s posture challenge to recharge Little Blue."
    ]
  },
  {
    "file": "demo-challenge-rest",
    "title": [
      "護眼休息",
      "Eye breaks"
    ],
    "caption": [
      "暫時放下螢幕，休息後回來記錄這次任務。",
      "Step away from the screen, then return to log the break."
    ]
  },
  {
    "file": "demo-shop",
    "title": [
      "積分商店",
      "Rewards shop"
    ],
    "caption": [
      "打開商店，看看累積的積分可以換什麼。",
      "Open the shop to see what your points can buy."
    ]
  }
];
const resources = {
  painNeck: "pain-neck-load",
  painMyopia: "pain-myopia-risk",
};

const $ = selector => document.querySelector(selector);
const all = selector => Array.from(document.querySelectorAll(selector));
const languageButton = $("#language");
const titleZH = document.title;
const meta = $('meta[name="description"]');
const descriptionZH = meta.content;
const strings = all("[data-t]").map(node => [node, node.textContent]);
const storageKey = "headup-site-language";
const tabs = all('[role="tab"]');
const menu = $("#menu");
const toggle = $("#hamburger");
const viewer = $("#viewer");
const screenImage = $("#screen");
const play = $("#play");
const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

let isEnglish = false;
let selected = 0;
let current = 0;
let timer = null;

function initialLanguage() {
  try {
    const saved = localStorage.getItem(storageKey);
    if (saved === "en" || saved === "zh-Hant") return saved;
  } catch { /* Private browsing may disable storage. */ }
  return navigator.language?.toLowerCase().startsWith("zh") ? "zh-Hant" : "en";
}

function asset(file) {
  return "assets/" + file + (isEnglish ? "-en" : "") + ".png";
}

function setLanguage(language) {
  isEnglish = language === "en";
  document.documentElement.lang = language;
  document.title = isEnglish ? "Head Up | Posture and eye care for kids" : titleZH;
  meta.content = isEnglish ? english.lead : descriptionZH;
  languageButton.querySelector("span").textContent = isEnglish ? "中文" : "EN";
  languageButton.setAttribute("aria-label", isEnglish ? "切換為繁體中文" : "Switch to English");
  for (const [node, zh] of strings) {
    node.textContent = isEnglish ? english[node.dataset.t] : zh;
  }
  for (const link of all("[data-resource]")) {
    link.href = asset(resources[link.dataset.resource]);
  }
  selectFeature(selected);
}

function setMenu(open) {
  menu.classList.toggle("open", open);
  toggle.setAttribute("aria-expanded", String(open));
}

toggle.addEventListener("click", () => setMenu(!menu.classList.contains("open")));
document.addEventListener("click", event => {
  if (!toggle.contains(event.target)) setMenu(false);
});
document.addEventListener("focusin", event => {
  if (!event.target.closest(".site-header")) setMenu(false);
});
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && menu.classList.contains("open")) {
    setMenu(false);
    toggle.focus();
  }
});
window.matchMedia("(max-width: 800px)").addEventListener("change", () => setMenu(false));

languageButton.addEventListener("click", () => {
  const next = isEnglish ? "zh-Hant" : "en";
  setLanguage(next);
  try {
    localStorage.setItem(storageKey, next);
  } catch { /* Switching still works for this page view. */ }
});

// Each tab links to the corresponding starting point in the full screenshot tour.
function selectFeature(index) {
  selected = index;
  tabs.forEach((tab, n) => {
    tab.setAttribute("aria-selected", String(n === index));
    tab.tabIndex = n === index ? 0 : -1;
    document.getElementById(tab.getAttribute("aria-controls")).hidden = n !== index;
  });
  const slide = tabs[index].dataset.slide;
  const phone = $(".phone img");
  const src = asset(slides[slide].file);
  if (phone.getAttribute("src") !== src) phone.src = src;
  phone.alt = slides[slide].title[Number(isEnglish)];
  for (const button of all("#features [data-tour]")) button.dataset.tour = slide;
}

tabs.forEach((tab, index) => {
  tab.addEventListener("click", () => selectFeature(index));
  tab.addEventListener("keydown", event => {
    const targets = {
      ArrowLeft: (index + tabs.length - 1) % tabs.length,
      ArrowRight: (index + 1) % tabs.length,
      Home: 0,
      End: tabs.length - 1,
    };
    if (!Object.hasOwn(targets, event.key)) return;
    event.preventDefault();
    const target = targets[event.key];
    selectFeature(target);
    tabs[target].focus();
  });
});

function renderSlide(index) {
  current = (index + slides.length) % slides.length;
  const slide = slides[current];
  const lang = Number(isEnglish);
  $("#viewer-title").textContent = slide.title[lang];
  screenImage.src = asset(slide.file);
  screenImage.alt = slide.title[lang];
  $("#caption").textContent = slide.caption[lang];
  $("#position").textContent = (current + 1) + " / " + slides.length;
}

function setPlaying(playing) {
  clearInterval(timer);
  timer = null;
  play.classList.toggle("playing", playing);
  const label = playing ? ["暫停", "Pause"] : ["播放", "Play"];
  play.querySelector("span").textContent = label[Number(isEnglish)];
  if (!playing) return;
  if (current === slides.length - 1) renderSlide(0);
  timer = setInterval(() => {
    if (!screenImage.complete) return;
    if (current === slides.length - 1) setPlaying(false);
    else renderSlide(current + 1);
  }, 6000);
}

function step(direction) {
  setPlaying(false);
  renderSlide(current + direction);
}

for (const button of all("[data-tour]")) {
  button.addEventListener("click", () => {
    viewer.classList.remove("resource");
    renderSlide(Number(button.dataset.tour));
    viewer.showModal();
    setPlaying(button.classList.contains("tour-link") && !reducedMotion.matches);
  });
}

for (const link of all("[data-resource]")) {
  link.addEventListener("click", event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    viewer.classList.add("resource");
    $("#viewer-title").textContent = link.textContent;
    screenImage.src = link.href;
    screenImage.alt = link.textContent;
    viewer.showModal();
  });
}

$("#previous").addEventListener("click", () => step(-1));
$("#next").addEventListener("click", () => step(1));
play.addEventListener("click", () => setPlaying(timer === null));
$("#close").addEventListener("click", () => viewer.close());
viewer.addEventListener("click", event => {
  if (event.target === viewer) viewer.close();
});
viewer.addEventListener("keydown", event => {
  if (viewer.classList.contains("resource")) return;
  if (event.key === "ArrowLeft") step(-1);
  if (event.key === "ArrowRight") step(1);
});
viewer.addEventListener("close", () => setPlaying(false));
document.addEventListener("visibilitychange", () => {
  if (document.hidden) setPlaying(false);
});

setLanguage(initialLanguage());
if (location.hash === "#pain") $("#pain").scrollIntoView();
