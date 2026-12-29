# قطع نوفا (Modules)

كل فولدر هنا = قطعة. أي تعديل هنا بيتوقّع ويتنشر لوحده (ورك فلو `modules.yml`) على فرع `modules-dist`،
ونوفا بيحدّثه من غير APK جديد (كل 6 ساعات، أو فورًا من `/modules`).

## القطعة
- `manifest.json`: `id` (نفس اسم الفولدر)، `name`، `version` (زوّده مع كل تعديل)، `api: 1`، `description`،
  `permissions`، `tools`، `commands`، `schedules`، `prompt`.
- `main.js`: الدوال اللي `tools` و`schedules` بتنادي عليها. كل دالة بتاخد object فيه الـ params وترجع نص.

## تحديث البيانات في الخلفية
- ممكن تضيف في المانيفست `"refresh": "refill"` وتعرّف الدالة `refill(args)` في القطعة.
- النواة بتطلب التحديث عند فتح التطبيق وتغيير إعدادات القطعة وتحميل نسخة جديدة. القطعة تقدر تطلبه من غير انتظار عن طريق `if (nova.refresh) nova.refresh()` عشان تفضل شغالة مع النسخ الأقدم.
- التحديث بيستخدم نفس صلاحيات القطعة. النواة بتشغّل مهمة واحدة لكل قطعة في المرة وبتجمع الطلبات المتزامنة في طلب إضافي واحد. طلب التحديث من جوه مهمة خلفية بيتجاهله النظام.
- المهلة ٣ دقايق لكل مهمة مجدولة أو تحديث و٢٠ ثانية للاستدعاء العادي. احفظ كل دفعة ناجحة قبل الخطوة اللي بعدها. انتهاء المهلة بيوقف السكربت حتى لو استخدم `try/catch`.
- في `nova.ai.ask` ممكن تحدد `timeoutMs` بين ١٠٠٠ و٦٠٠٠٠، في حدود الوقت المتبقي للمهمة.

## الصلاحيات
`net` (https بس)، `notify`، `ai`، `storage`، `memory`، `messages` (آخر رسايل شات)، `reply` (رد تلقائي —
النواة بتسمح بيه بس للناس اللي المستخدم اختارهم، وبحدود)، و`tools:<اسم أداة>` لاستخدام أداة من النواة.
الأدوات اللي محتاجة موافقة المستخدم (إرسال، مسح، دفع) مش متاحة للقطع.

## واجهة nova.*
- `nova.http.get(url, headers)` → `{status, body}` ، `nova.http.post(url, body, headers)` ، `nova.http.json(url)`
- `nova.ai.ask(prompt, {fast, system})` → نص
- `nova.tool.call(name, args)` → نص
- `nova.storage.get(key)` / `nova.storage.set(key, value)` (لكل قطعة لوحدها)
- `nova.storage.lock(fn)`: مفيش تغيير تاني من نفس القطعة طول ما `fn` شغالة (من v7.7.53، فاتأكد إنها موجودة الأول؛ ومفيش نت ولا AI جواها)
- `nova.memory.search(query, n)` → مصفوفة نصوص
- `nova.messages.recent(chat, n)` → `[{sender, text, time}]`
- `nova.reply.allowed(chat, group)` / `nova.reply.send(chat, text, group, app)`
- `nova.applock.sync({searchApps})` → `{store, apps, problems, search, usage_access}` (وحدة `applock` بس. القفل واللي مينفعش يتقفل في `AppLock.kt`. مش موجودة في النسخ القديمة)
- `nova.notify(title, text)` ، `nova.log(text)` ، `nova.now()`

## events (من v4.1)
`"events": [{"on": "message", "function": "onMessage"}]`: الدالة بتاخد `{app, pkg, chat, sender, text, group, time}`
لما توصل رسالة جديدة (بعد 20 ثانية سكوت في نفس الشات).

`"on": "prayer"` لوحدة `prayer` بس: النواة بتسأل وتستنى الرد لحد ثانيتين، وهي اللي بتنفذ. الشكل والحدود في `PrayerPolicy.kt`،
ولو الرد ما جاش أو طلع بره الحدود بتشتغل القواعد المدمجة. لحظة `watch` بتسأل «نتابع المكان حوالين الأذان ده؟» (الرد `none` بيوقف
المتابعة كلها)، و`stay` بتسأل «نسجّلها في الجامع؟» بعد دقايق جوه جامع معروف، والنواة ما بتقبلش أقل من المدة اللي المستخدم اختارها.
`mosques.tsv` قايمة جوامع مصر من OpenStreetMap (ترخيص ODbL)، والمقارنة بيها بتحصل على الموبايل بس.

## commands
عبارات جاهزة (`phrases`) بتشغّل أداة بـ `args` ثابتة فورًا من غير مودل، والنتيجة بتظهر للمستخدم زي ما هي.

## التوقيع
المفتاح الخاص في سر GitHub اسمه `NOVA_MODULES_KEY`. والمفتاح العام جوه نوفا (`ModuleSignature.kt`).
لو المفتاح اتغيّر، لازم APK جديد فيه المفتاح العام الجديد.
