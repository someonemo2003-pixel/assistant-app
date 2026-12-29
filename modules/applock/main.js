// The app lock's page. The lock itself, and what can never be locked, are in Nova (AppLock.kt and StoreGate.kt).

/**
 * The phone's own search: an app opened from its results counts as opened by hand. Nova takes only system apps with
 * "search" in their name. com.hihonor.search still has to be checked on the phone.
 */
var SEARCH_APPS = ['com.hihonor.search', 'com.google.android.googlequicksearchbox'];

/** What's locked now, or null on a Nova from before the lock. */
function sync() { return nova.applock ? nova.applock.sync({ searchApps: SEARCH_APPS }) : null; }

function statusText() {
  var s = sync();
  if (!s || s.error) return 'محتاجة تحديث نوفا الأول';
  var locked = (s.store ? ['Google Play'] : []).concat(s.apps || []);
  var lines = [locked.length ? '🔒 المقفول: ' + locked.join('، ') : '🔓 مفيش تطبيقات مقفولة'];
  if (locked.length && !s.usage_access) lines.push('⚠️ القفل مش شغال: فعّل إذن «الوصول إلى بيانات الاستخدام» لنوفا من إعدادات الموبايل.');
  (s.problems || []).forEach(function (p) { lines.push('ما اتقفلش ' + p); });
  return lines.join('\n');
}
