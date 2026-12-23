# نوفا

مساعد شخصي بالذكاء الاصطناعي لأندرويد، بيتكلم عامية مصرية. بتكلّمه بكلامك العادي، وهو بيفهم وينفّذ على الموبايل،
وكمان بيشتغل كأداة حماية وانضباط (حجب، وضع صارم، فلتر DNS، حماية تليجرام، الصلاة والعادات).

## التسطيب
1. افتح صفحة **Releases** في الـ repo ده من الموبايل.
2. نزّل آخر ملف `.apk` وسطّبه. لو الموبايل سألك، اسمح بالتسطيب من المصدر ده.
3. افتح نوفا وكمّل الإعداد: مفتاح API واحد على الأقل، والصلاحيات اللي محتاجها.

بعد كده نوفا بيحدّث نفسه لوحده من GitHub Releases (التحديث الكبير على الواي فاي)، وإعداداتك وذاكرتك بيفضلوا زي ما هما.

## بيعمل إيه
- **شات واحد دايم:** كل الكلام والأوامر وإشعارات نوفا والتقارير في شات واحد على الموبايل بس، مبيتمسحش.
  بيحمّل ١٠٠ رسالة بس ويجيب الأقدم لما تطلع لفوق، فمبيهنجش حتى مع ١٠٠ ألف رسالة (`scripts/one_chat_bench.py`).
- **أكتر من عقل بالترتيب:** Kimi ← Nemotron (على NVIDIA) ← Groq ← Gemini ← OpenRouter. لو واحد وقع ينقل للي بعده.
  وتقدر تضيف أي مزوّد بصيغة OpenAI من الإعدادات. المفاتيح متشفّرة بـ Android Keystore.
- **عقل سريع على الموبايل:** جمل قصيرة (منبه، مؤقت، فتح تطبيق، الصلاة، العادات) بتتنفذ من غير ذكاء اصطناعي،
  وبيتعلم من العقل الكبير.
- **التحكم في الموبايل:** يفتح أي تطبيق ويقرا الشاشة ويدوس ويكتب (Accessibility)، ويرد على الواتساب والإشعارات،
  والإيميل، والكالندر، والملفات، والتيرمنال (Termux وOpenCode).
- **تقرير كل ٣ أيام:** ملف واحد في الشات فيه الرسايل والإيميل، والمواعيد، ووقت الشاشة، واتفرجت على إيه، والأدوات،
  والأعطال. الأعطال بتفضل على الموبايل بس ومبتتبعتش لأي حد.
- **الذاكرة:** نوفا بيحفظ المعلومات المهمة عنك من الشات لوحده، وتقدر تشوفها وتعدّلها من «بياناتي».

## القطع (Modules)
نوفا نواة + قطع. القطع في فولدر `modules/`، وأي تعديل فيها بيتوقّع ويوصل للموبايل من غير APK جديد.
اكتب `/modules` في الشات عشان تشوفها أو تقفلها. التفاصيل في `modules/README.md`.

## للمطوّر
- Kotlin + Jetpack Compose، موديول واحد `app`. ملاحظات المعمارية في `AGENTS.md`، والتسليم الكامل في `docs/HANDOVER.md`.
- `build.yml` بيختبر ويبني مع كل push على `main`، وبيعمل Release بس لما يتعمل tag `vX` أو رسالة الـ commit فيها `[release vX]`.
- `modules.yml` بيوقّع القطع وينشرها على فرع `modules-dist`.
- الاختبارات في `app/src/test` (JUnit): `gradle :app:testDebugUnitTest` (Gradle 9.9.3، مفيش wrapper في الـ repo).

## Developer documentation (English)

Nova is a single-module Kotlin + Jetpack Compose Android app (`com.myassistant.app`, minSdk 33, targetSdk 35,
compileSdk 37.2, arm64 only) with its own design system, Pocket Universe, and no Material library.

- [docs/HANDOVER.md](docs/HANDOVER.md): start here (status, next steps, index)
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): stack, packages, AI routing, agent, tools, memory, services
- [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md): Windows 11 setup, build, test, debug, install
- [docs/SECURITY.md](docs/SECURITY.md): permissions and sensitive data
- [docs/DESIGN-SYSTEM.md](docs/DESIGN-SYSTEM.md): Pocket Universe and the moon
- [docs/RELEASES.md](docs/RELEASES.md): GitHub Actions and publishing
- [docs/KNOWN-ISSUES.md](docs/KNOWN-ISSUES.md): bugs, debt, performance

Quick build (JDK 21, Gradle 9.9.3, Android SDK platform 37.2, TDLib unpacked into `app/tdlib`; details in
DEVELOPMENT.md):

```
gradle :app:testDebugUnitTest :app:assembleDebug
```
