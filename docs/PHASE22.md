# المرحلة 22 — APK Studio: تعديل، إعادة بناء، توقيع، تثبيت

المرحلتين 20 و21 خلّوا Kilo **يقرأ** APK. المرحلة دي بتخلّيه **ينتج** APK جديد بإيده:

```
apk_patch  →  apk_sign  →  apk_install
(تعديل مورد + إعادة بناء zip)   (توقيع v2/v3)   (فتح مُثبِّت النظام)
```

## 1) `ApkArchive` — إعادة بناء الـ zip

الـ APK مجرد zip. `ApkArchive` بيفتحه كملفات بايتات، ويسمح بـ `replace` / `put` / `remove`،
وبيكتبه تاني بـ `ZipOutputStream`:

- الملفات الأصلية `lib/*.so` بتتخزن **STORE** (بدون ضغط) عشان الـ loader يقدر يعمل map ليها،
  والباقي deflate.
- توقيت ثابت لكل مدخل → نفس المدخلات بتطلع نفس البايتات.
- `withoutOldSignature()` بيشيل `META-INF/MANIFEST.MF` و`*.SF/*.RSA/*.DSA/*.EC` قبل أي توقيع جديد،
  لأن توقيع قديم جوّه APK موقّع من جديد = رفض من النظام.

## 2) `ResourcePatcher` — تعديل نص في `resources.arsc`

الحزمة (package) جوّه جدول الموارد بتشاور على القيم **بالفهرس** (index) مش بالإزاحة، فإعادة كتابة
صندوق النصوص مع الإبقاء على مقاطع الحزم كما هي بتطلّع جدول صحيح بقيمة جديدة.

- بيدعم صندوق UTF-8 و UTF-16.
- **بيرفض** الجداول اللي فيها style spans (`styled_pool_unsupported`) بدل ما يضيّع التنسيق بصمت.
- بيتحقق إن الجدول الجديد بيتقرأ فعلًا (`patch_invalid`) قبل ما يكتب أي حاجة.

## 3) `SigningKeys` + `ApkSignerTool` — توقيع حقيقي

- مفتاح RSA 2048 + شهادة X.509 **مكتوبة DER بإيدينا** (نسخة صغيرة من الترميز: SEQUENCE / INTEGER /
  OID / UTCTime / BIT STRING / [0] EXPLICIT)، من غير BouncyCastle.
- الشهادة بتتحقق فورًا بـ `CertificateFactory` + `verify(publicKey)` — لو الترميز غلط، العملية تفشل
  بدل ما تنتج APK مكسور.
- التوقيع عبر **`apksig`** (نفس المكتبة اللي `apksigner` مبنية عليها) بمخططي **v2 و v3**.
- `ApkSignerTool.verify` بيستخدم `ApkVerifier` — الاختبار بيتأكد إن التوقيع **مقبول فعلًا**،
  مش بس إن الملف اتغيّر.

## 4) `apk_install` — التثبيت بيد المستخدم

مفيش تثبيت صامت: التطبيق بيكتب الـ APK في `cache/updates/`، بيدّي مُثبِّت النظام رابط قراءة لمرة
واحدة عبر `FileProvider` (صلاحية `REQUEST_INSTALL_PACKAGES`)، والنظام بيعرض **اسم الحزمة والصلاحيات**
والمستخدم بيضغط «تثبيت». لو الـ APK مش موقّع، الأداة بترفض وتقول له يشغّل `apk_sign` الأول.

## الأدوات (بقيت 30)

| الأداة | اللي بتعمله |
|---|---|
| `apk_patch` | تستبدل نص في `resources.arsc`، تعيد بناء الـ zip، تكتب `.apk` جديد في مساحة الشغل |
| `apk_sign` | توقّع v2/v3 بمفتاح جديد وتطبع بصمة الشهادة SHA-256 |
| `apk_install` | تفتح مُثبِّت النظام لـ APK موقّع |

## الحدود — مكتوبة بصراحة

- التعديل بيطال **الموارد**، مش **الكود**. مفيش هنا smali → dex (تجميع)، فما ينفعش تضيف كلاس أو
  تعدّل دالة. `apk_patch` بيقول ده في وصفه وفي ناتجه.
- المفتاح بيتولّد لكل عملية، فالناتج **هوية تطبيق مختلفة**: بيتثبّت جنب الأصلي، مش تحديث ليه.
  (مفتاح ثابت ومحفوظ = المرحلة الجاية.)
- التعديل على `resources.arsc` بس؛ تعديل `AndroidManifest.xml` (AXML) وتعديل dex بيحتاجوا مرحلة
  تانية لأن الاتنين بيعيدوا حساب إزاحات.

## الاختبارات الجديدة (7 + 2 في المنفّذ)

| الاختبار | بيتأكد من إيه |
|---|---|
| `an archive is read, one entry replaced and written back intact` | نفس عدد المدخلات، المحتوى الجديد، والمانيفست سليم |
| `an old signature is removed before a new one is written` | `META-INF/CERT.RSA` اتشال والكود فضل موجود |
| `one text value in resources arsc is replaced` | "Mini App" → "Kilo Studio" والجدول بيتقرأ بـ 3 موارد |
| `text that is not in the table is refused, not invented` | `value_not_found` |
| `a generated key carries a certificate that verifies` | الشهادة صالحة، CN، وبصمة 95 حرف |
| `an apk signed with a fresh key verifies, and an unsigned one does not` | `ApkVerifier` قبل وبعد |
| `patch, sign, and the app the phone sees has the new label` | خط الأنابيب كامل + بلوك التوقيع مقروء |
| `an apk is patched, signed and handed to the installer` (منفّذ) | `apk_patch` → `apk_info` → `apk_sign` → `apk_install` |
| `an unsigned apk is refused by the installer` (منفّذ) | رفض واضح مع إرشاد لـ `apk_sign` |

## النتيجة

| البند | القيمة |
|---|---|
| البناء | يُملأ بعد CI |
| الاختبارات | يُملأ بعد CI |
| CI | يُملأ بعد CI |
| APK | يُملأ بعد CI |
