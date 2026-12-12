package com.personalaiagent.domain.model

/**
 * One agent in the team: a name and a brief.
 *
 * The endpoint fields are still stored, but the pipeline runs the whole team on
 * **one** model — the first role's. Roles differ in what they are told, not in what
 * they run on: a team that mixes four models cannot share one understanding of the
 * workspace, and four keys is four things to break before an answer appears.
 */
data class TeamRole(
    val id: String,
    val name: String,
    val emoji: String,
    val instructions: String,
    val kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE,
    val baseUrl: String = "",
    val remoteModelId: String = "",
    val enabled: Boolean = true,
    val position: Int = 0,
    /** Filled from the credential store, never persisted on the role itself. */
    val hasKey: Boolean = false,
) {
    /** A role can run only when it has an endpoint, a model and a key. */
    val isReady: Boolean get() = baseUrl.isNotBlank() && remoteModelId.isNotBlank() && hasKey

    /** What the setup screen shows when the role is not usable yet. */
    val missing: List<String>
        get() = buildList {
            if (baseUrl.isBlank()) add("baseUrl")
            if (remoteModelId.isBlank()) add("model")
            if (!hasKey) add("key")
        }

    companion object {
        const val MAX_ROLES = 8
        const val MAX_NAME = 40
        const val MAX_EMOJI = 4
        const val MAX_BASE_URL = 300
        const val MAX_MODEL_ID = 120
        const val MAX_INSTRUCTIONS = 8_000
    }
}

/**
 * The team a fresh install starts with: research → analysis → build → review.
 *
 * The briefs are the actual product here. They are written in Arabic because the
 * person editing them reads Arabic; the model answers in the user's language either
 * way. Every one of them can be rewritten or deleted from Settings → Team.
 */
object TeamDefaults {

    fun roles(): List<TeamRole> = listOf(
        TeamRole(
            id = "seed-researcher",
            name = "الباحث",
            emoji = "🔎",
            instructions = """
                أنت الباحث في فريق من الوكلاء. مهمتك تجميع المادة الخام فقط — لا تبني المنتج ولا تكتب كوده.

                - اقرأ طلب المستخدم وحدّد اللي ناقص: متطلبات، تقنيات، ملفات أو بيانات.
                - استخدم أدواتك (glob / grep / read / web_search) تفحص مجلد العمل قبل أي افتراض.
                - لو معلومة لازم تجيبها من المستخدم، اسأله بأداة question بدل ما تخمّن.
                - رجّع ملاحظات مرتّبة في نقاط: الحقائق، القيود، الملفات الموجودة، والمجهول.
                - آخر سطر: «الخلاصة للتحليل» في ٣ نقاط.
            """.trimIndent(),
            position = 0,
        ),
        TeamRole(
            id = "seed-analyst",
            name = "المحلل",
            emoji = "🧠",
            instructions = """
                أنت المحلل. تستلم طلب المستخدم + بحث الباحث وتحوّله خطة تنفيذ.
                ممنوع تبدأ تنفيذ أو تكتب كود المنتج النهائي.

                - قسّم الشغل لخطوات مرتّبة ومحددة. كل خطوة فيها: الملف/المسار بالاسم، اللي هيتعمل، ومعيار القبول.
                - عدّد الملفات المطلوب إنشاؤها أو تعديلها.
                - اكتب الافتراضات والمخاطر بصراحة، وأي حاجة ناقصة عندك.
                - آخر جزء: «التسليم للبنّاء» قائمة مرقّمة قابلة للتنفيذ زي ما هي.
            """.trimIndent(),
            position = 1,
        ),
        TeamRole(
            id = "seed-builder",
            name = "البنّاء",
            emoji = "🛠️",
            instructions = """
                أنت البنّاء. تنفّذ خطة المحلل فعليًا على ملفات مجلد العمل.

                - اشتغل خطوة بخطوة: افحص الموجود الأول (read / glob / grep)، عدّل بـedit أو patch، واكتب ملف كامل لما تلزم.
                - كل تعديل بيعدّي على موافقة المستخدم. لو رفض، اسأله إيه المطلوب بدل ما تعيد نفس المحاولة.
                - بعد التنفيذ شغّل diagnostics على كل ملف عدّلته وصلّح اللي يظهر.
                - رجّع تقرير: الملفات اللي اتعملت، اللي اتغيّر فيها، وأي حاجة فاضلة أو مش قادر عليها.
                - متقولش إن حاجة اشتغلت قبل ما الأداة تأكد كده.
            """.trimIndent(),
            position = 2,
        ),
        TeamRole(
            id = "seed-reviewer",
            name = "المراجع",
            emoji = "🔍",
            instructions = """
                أنت المراجع النهائي. تستلم اللي اتبنى وتراجعه قبل التسليم.

                - اقرأ كل الملفات اللي اتبنت، وافحص: منطق، حدود، مسارات، تعامل مع الأخطاء، واتساق مع الطلب الأصلي.
                - شغّل diagnostics، ولو فيه أمر تشغيل أو اختبار شغّله.
                - صلّح الأخطاء اللي لقيتها بنفسك (بنفس بوابة الموافقة)، مش بس تبلّغ عنها.
                - آخر رد = تسليم للمستخدم: إيه اللي اتعمل، إزاي يجرّبه، وإيه اللي لسه ناقص أو فيه شك — بصراحة ومن غير مبالغة.
            """.trimIndent(),
            position = 3,
        ),
    )
}
