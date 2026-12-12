# المرحلة 23 — فك smali

## الفكرة

الكود جوّه أي APK هو **bytecode** لـ Dalvik، مش نص. عشان تشوفه لازم تفكّه: تقرأ `code_item` لكل
دالة وتترجم كل تعليمة (2 بايت أو أكتر) لسطر smali. المرحلة دي بتعمل ده بالكامل.

## 1) `Dalvik` — جدول الأوامر كامل

جدول واحد لكل مجموعة أوامر dex 035/038/039:

- `nop … const-wide`, `move-*`, `if-*`, `cmp*`, `aget/aput`, `iget/iput`, `sget/sput`,
  `invoke-virtual/super/direct/static/interface` (+`/range`)، `unary`، `binary`، `2addr`،
  `lit16`، `lit8`، و أوامر dex 038+: `invoke-polymorphic`، `invoke-custom`،
  `const-method-handle`، `const-method-type`.
- كل أمر معاه **صيغة المعاملات** (`10x`, `12x`, `35c`, `3rc`, `45cc`, `51l`…) ونوع المرجع
  (`string` / `type` / `field` / `method` / `proto`).
- الجدول بيانات صريحة (سطر لكل opcode) عشان يتراجع ويتقرأ، مش `when` متشعّب.

## 2) `SmaliDisassembler` — من bytes لـ smali

الطريق: `class_def` → `class_data` (ترميز uleb128 بفروق الفهرس) → `code_item` → تعليمات.

بيطلّع نفس شكل `baksmali`:

```
.class public Lcom/example/mini/MainActivity;
.super Landroid/app/Activity;
.source "MainActivity.java"

.field private counter:I

.method public onCreate(Landroid/os/Bundle;)V
    .registers 3
    const-string v0, "https://api.example.com/v1/notes"
    return-void
.end method
```

- فك كل الصيغ الأساسية: سجلات 4/8/16 بت، حرفيات موقّعة، `const-wide` 64 بت، مراجع
  strings/types/fields/methods، ونطاقات `{v0 .. v3}`.
- **التفرّعات**: كل هدف بيتحوّل لليبل `:label_xxxx` وبيتعرض قبل التعليمة الصح.
- **payloads** (`packed-switch` / `sparse-switch` / `fill-array-data`): بتتعرف ويتخطى حجمها صح
  بدل ما تتفسّر كتعليمات، وبتتطبع كتعليق.
- النصوص بتتطبع بتهريب صح (`\"`, `\\n`, `\\u00xx`).

## 3) الأداة

`apk_smali(path, class, limit)` — بتفك كلاس واحد وتطلع النص (بقى 31 أداة).
الوصف والـ system prompt بيقولوا بصراحة: **قراءة بس — مفيش مُجمِّع smali → dex**.

## الاختبارات (5 جديدة)

| الاختبار | بيتأكد من إيه |
|---|---|
| `a class is printed the way baksmali prints it` | `.class` / `.super` / `.field` / `.method` / `.registers` / `.end method` |
| `instructions are decoded with their operands` | `const-string v0, "https://…"` و`return-void` من bytecode حقيقي |
| `every method of a class is disassembled` | `fetchNotes()` و`const/4 v0, #0` و`return-object v0` |
| `a class that is not in the apk is reported` | خطأ واضح |
| `the opcode table covers the whole bytecode set` | عيّنات من أول الجدول وآخره (256 مدخل) |

الـ fixture نفسه بقى فيه **bytecode حقيقي**: `const-string` + `return-void`، و`const/4` +
`return-object`.

## الحدود — والخطوة الجاية

- **فك** smali ✅ — **تجميع** smali → dex ❌. ده مش سطر واحد: محتاج ترميز dex كامل (جدول نصوص
  جديد، إعادة بناء `code_item`، تثبيت الفروع، حساب checksum/signature) ومُجمِّع لكل صيغة أمر.
- التعديل الحالي على **الموارد** (`apk_patch`). تعديل الكود = المرحلة الجاية (مُجمِّع smali).

## النتيجة

| البند | القيمة |
|---|---|
| البناء | `:app:assembleDebug` ✅ |
| الاختبارات | **345 ناجح، 0 فاشل** |
| CI | [`48323096032`](https://github.com/123amramr123amr-svg/Kilo/actions/runs/48323096032) — success عند `8d44308` |
| APK | `personal-ai-agent-debug.apk` — **20,106,235 بايت** |

### اللي اتصادف واحنا بنبني

- استعلام باسم فيه نقاط (`com.example.Foo`) كان لازم يتقارن مع وصف فيه شرطات (`Lcom/example/Foo;`).
- قراءة أول تعليمة كانت بتقرأ من الـ dex بدل من مصفوفة التعليمات.
- رأس المقطع (`ResChunk_header`) = 2 بايت نوع + 2 بايت حجم رأس + 4 بايت حجم، مش 3×4.
