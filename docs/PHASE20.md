# المرحلة 20 — قراءة APK جوّه التطبيق (دمج قدرة «APK Agent»)

## من فين جت الفكرة

صاحب المشروع رفع على درايف ملف `APK Agent (1).apk` (63 ميجا) وقال إنه برنامج عمله وهو أحسن من
Kilo. الملف اتقرأ بالكامل — التفاصيل في [`APK-AGENT-STUDY.md`](APK-AGENT-STUDY.md):

- حزمة `com.apkagent.app`، إصدار `0.10`، minSdk 28، targetSdk 36.
- جوّاه `jadx` + `smali/baksmali` + `R8` + `javac` + `apksig` + stubs لـ Android 23…36.
- ثلاث صلاحيات خطيرة: `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`, `FOREGROUND_SERVICE`.
- أدوات: `class_summary`, `graph`, `add_class`, `add_resource`, `add_xml_element`, `add_to_manifest`,
  `undo_change`, `build_apk`… + 18 ملف مهارات نصية.

يعني: **وكيل بيعدّل تطبيقات APK على الموبايل**. القدرة اللي Kilo ما كانش عندهاش هي **قراءة APK**،
ودي اللي اتنقلت في المرحلة دي.

## اللي اتحوّل فعلًا

### 1) قارئ AXML حقيقي (مكتوب من الصفر)

`AndroidManifest.xml` جوّه أي APK مش نص: هو شجرة ثنائية بصندوق نصوص وفهارس. `AxmlParser` بيقرأ:

- صندوق النصوص (UTF-8 و UTF-16).
- عناصر البداية/النهاية، والخصائص بقيمها المكتوبة (`string` / `int` / `bool` / `hex`).

مفيش مكتبة خارجية، ومفيش `apktool`، وكله Kotlin خالص اشتغل على JVM في الاختبارات.

### 2) `ApkInspector`

| الوظيفة | بتعمل إيه |
|---|---|
| `inspect(bytes)` | يفتح الـ APK كـ zip ويرجّع: المانيفست (حزمة، إصدار، SDK، صلاحيات، أنشطة، خدمات، مستقبلات، مزوّدات)، عدد الـ dex، الـ ABIs الأصلية، هل موقّع، وقائمة المدخلات |
| `classDescriptors(dex)` | أسماء الكلاسات من جدول نصوص dex (`Lcom/example/Thing;`) — مع رفض أي اسم قصير أو فيه مسافة عشان المسح ما يخترعش كلاس من زنزانة باينري |
| `search(bytes, query)` | بحث نصّي جوّه dex والموارد والمانيفست (روابط، أسماء كلاسات، نصوص) |
| `parseManifest(axml)` | قراءة المانيفست لوحده (مستخدمة في الاختبارات وفي التشخيص) |

### 3) الملفات الثنائية بقت مقروءة

`WorkspaceRepository.readBytes(path, maxBytes)` + تنفيذ SAF (قراءة متدرّجة 64KB) + نسخة الاختبار.
سقف `MAX_APK_BYTES = 64 MB` — أكبر من أكبر تطبيق واقعي، وأصغر من إن الموبايل يقع من OOM.

### 4) ثلاث أدوات جديدة للوكيل

| الأداة | اللي بترجّعه |
|---|---|
| `apk_info` | «APK: 63.2 MB · 306 entries · 7 dex · signed» + الحزمة والإصدار والـ SDK والصلاحيات والمكوّنات والـ ABIs وعدد الكلاسات |
| `apk_files` | مدخلات الـ zip بأحجامها، مع فلتر بادئة (`lib/`، `res/`) وحد أقصى |
| `apk_search` | نص مطلوب جوّه الـ APK (روابط، كلاسات، نصوص) |

والـ system prompt بقى بيقول للموديل بصراحة: الأدوات دي **قراءة بس** — مفيش فك smali ولا إعادة
بناء ولا توقيع ولا تثبيت، فما يوعدش المستخدم بحاجة مش قادر يعملها.

### 5) Fixture حقيقي للاختبارات

`tools/make-apk-fixture.py` بيبني `app/src/test/resources/fixtures/mini.apk` (1.5 KB): zip فيه
`AndroidManifest.xml` **AXML حقيقي** (صندوق نصوص + خريطة موارد + عناصر)، `classes.dex` فيه أسماء
كلاسات وروابط، مكتبة `.so`، ومورد. الاختبارات بتقرأ الملف ده كأنه جاي من الموبايل — مش mock.

## الاختبارات الجديدة

| الاختبار | بيتأكد من إيه |
|---|---|
| `the manifest is read out of binary xml` | الحزمة `com.example.mini`، الإصدار `1.2 (7)`، SDK 24→34، الاسم، الأنشطة/الخدمات/المستقبلات/المزوّدات |
| `permissions are listed with their full names` | `INTERNET` و `CAMERA` بأسمائهم الكاملة |
| `entries native abis and the signature are reported` | وجود `classes.dex` و`lib/arm64-v8a/libmini.so`، ABI واحد، dex واحد، موقّع |
| `class names come out of the dex string table` | `Lcom/example/mini/MainActivity;` و`ApiClient` |
| `searching finds a url and a class inside the apk` | البحث بيرجّع الرابط واسم الكلاس |
| `something that is not an apk is refused, not parsed` | خطأ `not_an_apk` بدل قراءة زبالة |
| `an empty search is an error the model can act on` | خطأ `query` واضح |
| 3 اختبارات في `AgentToolExecutorTest` | `apk_info` عبر الأداة، `apk_files` بفلتر `lib/`، `apk_search`، وملف مش APK بيرجّع `ERROR` |

## اللي **ما** اتعملش، وليه

فك smali وإعادة البناء والتوقيع والتثبيت = `jadx` + `smali` + `R8` + `apksig` +
`REQUEST_INSTALL_PACKAGES`. ده تغيير في نموذج الأمان كله (تطبيق بيعدّل تطبيقات تانية)، ومش ممكن
يتسلّم «شغّال» في مرحلة واحدة بدون اختبارات حقيقية. الأمانة أهم من الادعاء، والخطة على مراحل مكتوبة
في نهاية ملف الدراسة.

## النتيجة

| البند | القيمة |
|---|---|
| البناء | `:app:assembleDebug` ✅ |
| الاختبارات | **325 ناجح، 0 فاشل** (كانوا 312 قبل المرحلة 19، و315 قبل دي) |
| CI | [`47861900905`](https://github.com/123amramr123amr-svg/Kilo/actions/runs/47861900905) — success عند `e1919df` |
| APK | `personal-ai-agent-debug.apk` — **19,876,359 بايت**، اتحُدّث 2026-12-07 16:13 UTC |

رابط التحميل: <https://github.com/123amramr123amr-svg/Kilo/releases/download/phase1-debug/personal-ai-agent-debug.apk>

أول محاولة CI فشلت في اختبارين قديمين كانوا بيثبّتوا عدد الأدوات على ٢٢ — العدد بقى ٢٥ بعد إضافة
`apk_info` و`apk_files` و`apk_search`، فاتحدّثوا.
