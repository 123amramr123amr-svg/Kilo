# APK Agent — قراءة برنامج المستخدم ومقارنته بـ Kilo

الملف اللي على درايف: **`APK Agent (1).apk`** — 63,191,054 بايت. اتقرأ كده:

- فك الـ APK كـ ZIP (306 مدخل) وقراءة `AndroidManifest.xml` كـ **AXML ثنائي**.
- استخراج أسماء الكلاسات من `classes*.dex` (7 ملفات dex).
- قراءة `assets/skills/*.md` — 18 ملف مهارات نصية.
- قراءة أسماء الكلاسات الخاصة بالتطبيق (`com/apkagent/app/**`، 584 اسم).

## اللي طلع من الملف

| البند | القيمة |
|---|---|
| الحزمة | `com.apkagent.app` |
| الاسم / الإصدار | APK Agent — `0.10` (versionCode 10) |
| SDK | minSdk 28 → targetSdk 36 |
| الصلاحيات | `INTERNET`, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`, `FOREGROUND_SERVICE` (+`DATA_SYNC`), `POST_NOTIFICATIONS` |
| المكوّنات | `MainActivity`, `AgentWorkService` (foreground), `InstallReceiver` |
| dex | 7 ملفات، مع `jadx`, `baksmali/smali`, `R8`, `javac`, `apksig` جوّه الـ APK نفسه |
| أصول | `stubs.jar`, `frameworks/android-23…36.apk`, `android/attrs*.xml`, `res-map.txt` |

## إيه اللي بيعمله فعلًا

من أسماء الكلاسات والأدوات والمهارات، البرنامج **وكيل ذكاء اصطناعي شغّال على الموبايل بيعدّل تطبيقات APK**:

- `ApkRepo`, `ApkInfo`, `BinaryXml` → فتح أي APK على الجهاز وقراءة المانيفست والموارد.
- `CodeIndex` + أدوات `class_summary` و`graph` → فهرسة الكود وفهم مين بيستخدم مين.
- `ApkBuilder` + أدوات `add_class`, `add_resource`, `add_xml_element`, `add_to_manifest`, `undo_change` → تعديل smali/موارد وإعادة البناء والتوقيع والتثبيت (`InstallReceiver`).
- أدوات قراءة/تعديل: `read_file`, `edit_file`, `list_files`, `search`, `grep`, `remember`, `ask_user`.
- `assets/skills` = 18 مهارة نصية بعناوين عربية و`when:` trigger (`recon`, `smali-core`, `fix-crash`, `safe-edit`, `obfuscation`, `parallel-work`…).
- واجهة: شات + `PlanBar` + خطوات + تبويبات (Files / Changes / Info) + `ViewerScreen` + فريق أدوار + عدّاد استخدام.

**نقطة قوته الحقيقية:** إنه بيشتغل على APK جوّه الموبايل — تحليل، تعديل، بناء، توقيع، تثبيت. وده بالظبط اللي Kilo ما بيعملوش.

## المقارنة

| القدرة | APK Agent | Kilo قبل المرحلة 20 |
|---|---|---|
| شات مع موديلات متعددة | ✅ | ✅ (OpenAI-compatible + Anthropic، مفاتيح مشفّرة) |
| أدوات ملفات في مجلد شغل | ✅ | ✅ (SAF، مسارات آمنة) |
| تعديل كود + فحص + تشغيل shell | ✅ (smali/java) | ✅ (kotlin/java/js…) |
| **تحليل APK** (حزمة/صلاحيات/مكوّنات/كلاسات) | ✅ | ❌ **كان ناقص** |
| **فك وتعديل وإعادة بناء APK** | ✅ | ❌ (مش موجود، ومقصود) |
| تثبيت APK | ✅ (`REQUEST_INSTALL_PACKAGES`) | ❌ |
| فريق أدوار | ✅ | ✅ |
| تراجع عن التعديلات (undo) | ✅ | ✅ (checkpoints) |
| خطط/خطوات/سجل تنفيذ | ✅ | ✅ |
| اختبارات + CI أخضر | غير معروف | ✅ 315 اختبار |

## اللي اتعمل فعلًا في المرحلة 20 (الدمج)

نقلت **القدرة اللي كان Kilo ناقصها** — قراءة APK — بالكود الكامل والاختبارات، من غير نسخ كود جاهز
(الـ APK مترجم، مفيش سورس): اتكتب من الصفر في Kotlin:

1. `ApkInspector` — قراءة zip + **قارئ AXML ثنائي** + استخراج كلاسات من dex + بحث نصّي، بدون أي مكتبة خارجية.
2. `WorkspaceRepository.readBytes` — الملفات الثنائية بقت قابلة للقراءة (كان النص بس).
3. ثلاث أدوات جديدة: `apk_info`, `apk_files`, `apk_search` + سطر في الـ system prompt.
4. Fixture حقيقي (`mini.apk`) + مولّد ليه (`tools/make-apk-fixture.py`) + 10 اختبارات.
5. **المرحلة 21:** `ArscParser` (جدول الموارد) و`DexFile` (ملخص كلاس: الحقول والدوال) + أداتين
   `apk_class` و`apk_resources` — يعني اللي كان بيعمله `class_summary` و`BinaryXml` عندك، بس قراءة.
6. **المرحلة 22:** `apk_patch` (تعديل مورد + إعادة بناء zip) و`apk_sign` (v2/v3 عبر `apksig`)
   و`apk_install` (مُثبِّت النظام) — يعني بقى بيطلّع APK جديد قابل للتثبيت، وده قلب برنامجك.

## اللي **ما** اتعملش، وليه

- **فك smali / إعادة بناء / توقيع / تثبيت**: محتاج jadx + smali + R8 + apksig + `REQUEST_INSTALL_PACKAGES`.
  ده تغيير في نموذج الأمان كله (تطبيق بيعدّل تطبيقات تانية)، ومش ممكن أسلّمه «شغّال» في مرحلة واحدة
  بلا اختبارات حقيقية. الأمانة هنا أهم من الادعاء.
- نسخ كود برنامجه: مستحيل — الـ APK مترجم ومفيش سورس.

## لو عايز الدمج يكمل

الخطوة المنطقية الجاية: «تعديل APK» على مراحل — (1) قراءة الموارد والقيم (`resources.arsc`)،
(2) استخراج smali لكلاس واحد، (3) إعادة تجميع APK بدون توقيع، (4) توقيع v2 بمكتبة `apksig`. كل خطوة
باختبارات قبل اللي بعدها.
