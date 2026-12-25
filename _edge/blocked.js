const why = (location.hash || '#').slice(1);
const T = {
  adult: ['🛡️', 'محتوى مش مناسب', 'الحظر ده ثابت ومالوش إلغاء. اقفل الصفحة وكمّل يومك، انت أقوى من ده.'],
  social: ['📵', 'السوشيال ميديا مقفولة', 'فيسبوك وانستجرام وتيك توك مقفولين هنا. وقتك أغلى.'],
  shorts: ['⏸️', 'مفيش شورتس', 'الشورتس بتاكل الوقت والتركيز. شوف فيديو عادي بدالها.'],
  channel: ['🚫', 'القناة دي محظورة', 'انت اللي حظرتها بنفسك.'],
  site: ['🚫', 'الموقع ده محظور', 'انت اللي حظرته بنفسك. ارجع لشغلك.']
}[why] || ['🛡️', 'الصفحة دي محظورة', ''];
document.getElementById('icon').textContent = T[0];
document.getElementById('title').textContent = T[1];
document.getElementById('text').textContent = T[2];
document.getElementById('back').onclick = () => { if (history.length > 1) history.back(); else location.replace('https://www.bing.com/'); };
if (why !== 'channel' && why !== 'shorts') chrome.runtime.sendMessage({ type: 'blocked', why }).catch(() => {});
