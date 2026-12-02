# قطع نوفا (Modules)

كل فولدر هنا = قطعة. أي تعديل هنا بيتوقّع ويتنشر لوحده (ورك فلو `modules.yml`) على فرع `modules-dist`،
ونوفا بيحدّثه من غير APK جديد (كل 6 ساعات، أو فورًا من `/modules`).

## القطعة
- `manifest.json`: `id` (نفس اسم الفولدر)، `name`، `version` (زوّده مع كل تعديل)، `api: 1`، `description`،
  `permissions`، `tools`، `commands`، `schedules`، `prompt`.
- `main.js`: الدوال اللي `tools` و`schedules` بتنادي عليها. كل دالة بتاخد object فيه الـ params وترجع نص.

## الصلاحيات
`net` (https بس)، `notify`، `ai`، `storage`، `memory`، و`tools:<اسم أداة>` لاستخدام أداة من النواة.
الأدوات اللي محتاجة موافقة المستخدم (إرسال، مسح، دفع) مش متاحة للقطع.

## واجهة nova.*
- `nova.http.get(url, headers)` → `{status, body}` ، `nova.http.post(url, body, headers)` ، `nova.http.json(url)`
- `nova.ai.ask(prompt, {fast, system})` → نص
- `nova.tool.call(name, args)` → نص
- `nova.storage.get(key)` / `nova.storage.set(key, value)` (لكل قطعة لوحدها)
- `nova.memory.search(query, n)` → مصفوفة نصوص
- `nova.notify(title, text)` ، `nova.log(text)` ، `nova.now()`

## commands
عبارات جاهزة (`phrases`) بتشغّل أداة بـ `args` ثابتة فورًا من غير مودل، والنتيجة بتظهر للمستخدم زي ما هي.

## التوقيع
المفتاح الخاص في سر GitHub اسمه `NOVA_MODULES_KEY`. والمفتاح العام جوه نوفا (`ModuleSignature.kt`).
لو المفتاح اتغيّر، لازم APK جديد فيه المفتاح العام الجديد.
