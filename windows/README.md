# نوفا للابتوب (Nova Guard لويندوز)

حماية نوفا على اللابتوب. برنامج واحد (`nova-windows.exe`) بيشتغل كخدمة ويندوز بصلاحية SYSTEM.

## بيعمل إيه
1. **حظر المواقع على الجهاز كله:** قايمة الحظر المشتركة (نفس `modules/blocklist`) بتتكتب في ملف hosts، وفي قواعد Edge وChrome وFirefox (بتحظر الموقع وكل اللي تحته).
2. **DNS العيلة:** Cloudflare Family (1.1.1.3 / 1.0.0.3) على كل كروت النت، والـ DNS الآمن (DoH) مقفول في ويندوز والمتصفحات، وخدمات الـ DoH المعروفة محظورة في hosts، وإعدادات كارت النت مقفولة حتى على الأدمن.
3. **إضافة نوفا في Edge:** نفس إضافة `extensions/edge`، بتتحط في `C:\ProgramData\Nova\edge` وبتتحدّث لوحدها. لو الإضافة مش موجودة أو مقفولة في أي بروفايل، Edge مبيفتحش غير صفحاته (`edge://`) لحد ما ترجع. InPrivate والضيف وإضافة بروفايلات جديدة مقفولين.
4. **بيرجّع أي تغيير لوحده:** كل 30 ثانية بيرجّع hosts والـ DNS والقواعد. الخدمة مينفعش توقف أو تتمسح من الأدمن، ولو اتقفلت بالعافية ويندوز بيشغّلها تاني. الفولدرات وملف hosts محدش يكتب فيهم غير الخدمة.
5. **تحديث تلقائي:** قايمة الحظر والإضافة كل 30 دقيقة من `modules-dist` (موقّعين)، والبرنامج نفسه كل 6 ساعات من GitHub Releases (`win-v*`، موقّع بنفس المفتاح). لو تحديث جديد فضل يقع، بيرجع للقديم لوحده.

## التسطيب
1. نزّل `nova-windows.exe` من آخر release اسمها `win-v...`.
2. شغّله، ووافق على صلاحية الأدمن. (ويندوز ممكن يقول "Windows protected your PC" لأن البرنامج مش موقّع من مايكروسوفت: More info ← Run anyway.)
3. في Edge: `edge://extensions` ← شغّل Developer mode ← Load unpacked ← اختار `C:\ProgramData\Nova\edge`. في كل بروفايل.

تشوف الحالة بإنك تشغّل `nova-windows.exe` تاني، أو `"C:\Program Files\Nova\nova.exe" status`.
السجل في `C:\ProgramData\Nova\nova.log`.

## الشيل
مفيش شيل فوري. `"C:\Program Files\Nova\nova.exe" uninstall` بيطلب الشيل، والحماية بتفضل شغالة 72 ساعة وبعدين بتتشال لوحدها (وترجع الـ DNS وhosts والقواعد زي ما كانوا). `nova.exe cancel-uninstall` بيلغي الطلب.

## للمطوّر
- Go، فولدر `windows/`. `./windows/build.sh` بيبني الـ exe (بينسخ قايمة الحظر والإضافة جوّاه كنسخة احتياطية).
- `go test ./...` من جوه `windows/` (بيشتغل على لينكس).
- release جديدة: غيّر `windows/VERSION` وادمج في main. الـ workflow `windows.yml` بيبني ويوقّع وينشر `win-v<VERSION>` من غير ما يبقى "latest" (عشان تحديث الأندرويد).
- الإضافة على اللابتوب بتتحمّل unpacked بـ `key` ثابت في الـ manifest (`extensionPublicKey`)، فالـ id دايمًا `fdhhfkaplpkndlmmnlaebnjjpfciokol`. Edge مبيقبلش force-install لإضافة من بره المتجر على جهاز مش تبع شركة، عشان كده Edge بيتقفل لحد ما تتحمّل.
