// The prayer rules. Nova asks decide() at each prayer moment and carries the answer out itself: the times, alarms,
// lock screen, records and places all stay in Nova. The same rules are built in (PrayerPolicy.kt) and used whenever
// this module can't answer, or answers outside the limits set there.
//
// f: { v, moment: adhan | recheck | unlock | half | watch | stay, prayer, friday, atMosque, lockHere, moving, screenOn,
//      detect, stayed, arrivedAfter, minStay }   (minutes; detect = this adhan is followed with location readings)
// → { do: mosque | stay | notify | hold | remind | watch | none } · { do: 'wait', waitMinutes } · { do: 'lock', min, max }

function decide(f) {
  if (f.v !== 1) return null; // a newer Nova: let it use its own rules
  if (f.moment === 'half') return { do: 'remind' };
  // 'none' here switches the mosque recognition off for everyone, without a new APK.
  if (f.moment === 'watch') return { do: 'watch' };
  if (f.moment === 'stay') return { do: f.stayed >= f.minStay ? 'mosque' : 'none' };
  if (f.moment === 'adhan' && f.atMosque) return { do: f.detect ? 'stay' : 'mosque' };
  if (f.detect && f.atMosque) return { do: 'none' }; // arrived after the adhan: no lock inside a mosque
  if (!f.lockHere) return { do: f.moment === 'adhan' ? 'notify' : 'none' };
  if (f.moving) return { do: 'wait', waitMinutes: 3 };
  if (!f.screenOn) return { do: 'hold' };
  var friday = f.prayer === 'dhuhr' && f.friday;
  // Locked from the start, or at the first unlock after it: then "صليت" shows at once.
  return { do: 'lock', min: f.moment === 'unlock' ? 0 : friday ? 25 : 7, max: friday ? 60 : 20 };
}
