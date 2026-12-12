# المرحلة 21 — قراءة أعمق: جدول الموارد وملخص الكلاسات

المرحلة 20 خلّت Kilo يقرأ «غلاف» الـ APK: الحزمة، الصلاحيات، المكوّنات، المدخلات، أسماء الكلاسات.
المرحلة دي بتنزل مستوى: **قيمة `@string/app_name` الحقيقية**، و**محتوى الكلاس نفسه** (الحقول
والدوال وتوقيعاتها) — من غير فك بايت كود ولا مكتبة خارجية.

## 1) `ArscParser` — قراءة `resources.arsc`

`resources.arsc` هو الجدول اللي كل `@string/...` و`@style/...` في التطبيق بيشاور عليه، وشكله شجرة
مقاطع: رأس الجدول، صندوق نصوص فيه كل القيم، ثم حزمة لكل `package id`، وجوّه كل حزمة مقطع لكل نوع
(`string`, `style`, `drawable`…) فيه مدخلات بحجم ثابت.

اللي اتعمل:

- قراءة صندوق النصوص (UTF-8 و UTF-16) وقيم الموارد.
- قراءة الحزم وأنواعها ومفاتيحها وحساب المعرّف الكامل `0x7f010000`.
- تدعيم المدخلات المتفرقة (sparse) والمدخلات المركّبة (bag) — الأخيرة بتظهر بالاسم والمعرّف بدون قيمة.
- `ResourceTable.resolve("0x7f010000")` → `string/app_name = "Mini App"`.

النتيجة على شاشة `apk_info`: بدل ما يقول `label: 0x7f010000`، بقى يقول
`label: Mini App (string/app_name)`، و`theme: Theme.Mini (style/AppTheme)`.

## 2) `DexFile` — ملخص كلاس من جدول الـ dex

الـ dex مش نص: جداول مفهرسة (`string_ids`, `type_ids`, `proto_ids`, `field_ids`, `method_ids`) ثم
`class_def` لكل كلاس بيشاور على `class_data` — الحقول والدوال متخزّنة كفروق في الفهرس (index deltas
بترميز `uleb128`).

اللي اتعمل:

- قراءة الجداول كلها وبناء الأسماء والتوقيعات: `public void onCreate(Bundle)`.
- تحويل الوصف (`Lcom/example/MainActivity;`) لاسم مقروء، والمصفوفات (`[I` → `int[]`).
- البحث بالاسم الكامل أو الوصف أو جزء من الاسم.
- **مفيش فك بايت كود**: البرنامج بيقول «الكلاس ده فيه إيه»، مش «بيعمل إيه». ده حد واضح ومقصود.

## 3) أداتان جديدتان (بقى 27 أداة)

| الأداة | اللي بترجّعه |
|---|---|
| `apk_class` | `com.example.mini.MainActivity extends android.app.Activity` + الحقول + توقيعات الدوال |
| `apk_resources` | قائمة موارد من `resources.arsc` (`0x7f010000 string/app_name = Mini App`)، مع فلتر |

## 4) الـ fixture بقى APK حقيقي بالكامل

`tools/make-apk-fixture.py` بقى بيبني:

- `AndroidManifest.xml` — AXML حقيقي، و`label`/`theme`/`icon` **مراجع موارد** مش نصوص.
- `resources.arsc` — جدول حقيقي: صندوق قيم + حزمة `0x7f` اسمها `com.example.mini` + أنواع
  `string/style/drawable` + 3 مدخلات.
- `classes.dex` — **أقسام dex حقيقية**: 20 نص، 11 نوع، 3 prototypes، 4 حقول، 3 دوال، 3 كلاسات،
  و`class_data` بترميز uleb128، مع SHA-1 و Adler32 محسوبين صح.
  (بدون بايت كود — للقراءة مش للتنفيذ، ومكتوب كده في السكربت نفسه.)

## الاختبارات الجديدة

| الاختبار | بيتأكد من إيه |
|---|---|
| `the label and theme resolve through the resource table` | `0x7f010000` → `string/app_name` → `Mini App`، والثيم `style/AppTheme` → `Theme.Mini`، وعدد الموارد 3 |
| `a class summary comes out of the dex class table` | اسم الكلاس، الـ super، الحقل `int counter`، وتوقيعي `onCreate` و`refresh` |
| `every class in the apk is listed with its methods` | الثلاثة كلاسات بترتيبهم وحقولهم، و`Note` بلا دوال |
| `a class that is not there is reported, not invented` | خطأ `class_not_found` |
| `apk_class summarises a class, apk_resources lists the table` | الأدوات الجديدة من خلال المنفّذ، و`apk_info` بيوري الليبل محلول |

## النتيجة

| البند | القيمة |
|---|---|
| البناء | `:app:assembleDebug` ✅ |
| الاختبارات | **330 ناجح، 0 فاشل** (كانوا 325) |
| CI | [`47904965279`](https://github.com/123amramr123amr-svg/Kilo/actions/runs/47904965279) — success عند `0ca5edf` |
| APK | `personal-ai-agent-debug.apk` — **19,892,743 بايت**، اتحُدّث 2026-12-07 19:58 UTC |

رابط التحميل: <https://github.com/123amramr123amr-svg/Kilo/releases/download/phase1-debug/personal-ai-agent-debug.apk>

### ملاحظات من التشغيل

- أول بناء فشل لأن `val class` اسم ممنوع في Kotlin (كلمة محجوزة) — اتسمّى `parsed`.
- بعدها فشل اختبار واحد لأن الـ fixture كان بيخزّن اسم الكلاس بدون `L…;`؛ الـ dex الحقيقي
  بيخزّن الوصف كامل، فاتصلّح المولّد وأصبحت الأوصاف والتوقيعات مطابقة لـ dex حقيقي.
- GitHub نفسه تأخّر في تشغيل الـ workflow لبعض الوقت (تشغيل واحد رجع `startup_failure` من غير
  سبب في الملف)، ورجع طبيعي بعد إعادة الدفع.
