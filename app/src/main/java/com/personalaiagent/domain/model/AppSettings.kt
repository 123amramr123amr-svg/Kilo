package com.personalaiagent.domain.model

data class AppSettings(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val theme: ThemeMode = ThemeMode.MIDNIGHT,
    val ttsEnabled: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val streamingEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val displayName: String = "",
    val createdAt: Long = 0L,
    /** SAF tree URI of the folder the agent may work in (null = not chosen). */
    val workspaceUri: String? = null,
    val workspaceName: String? = null,
    /** Master switch for the file tools. */
    val agentFileToolsEnabled: Boolean = true,
    /**
     * Ask clarifying questions and show a task list before starting work.
     * Off by default: it costs a whole extra round trip before the answer starts,
     * and the toggle in the composer turns it back on whenever it is wanted.
     */
    val reviewRequests: Boolean = false,
    /**
     * Write file changes without showing the diff first.
     * Off by default: the agent proposes, the user applies.
     */
    val autoApproveEdits: Boolean = false,
    /** Show the live "what is the agent doing" panel in the chat. */
    val showAgentActivity: Boolean = true,
    /**
     * Route each message through the team of roles instead of one model.
     * Off by default: it costs one call per role, so it is opt-in.
     */
    val teamMode: Boolean = false,
    /** Conversations the user pinned to the top of the history list. */
    val pinnedConversations: Set<String> = emptySet(),
    /**
     * Plain chat: the model answers from what it knows and from this conversation,
     * with no tools at all. The opposite of agent mode, switched from the composer.
     */
    val plainChat: Boolean = false,
) {
    val hasWorkspace: Boolean get() = !workspaceUri.isNullOrBlank()

    /**
     * Whether the tools are offered at all.
     *
     * One place for the rule, so a new screen cannot forget one of the three
     * conditions: a workspace has to be connected, the master switch has to be on,
     * and the chat has to be in agent mode.
     */
    val toolsAllowed: Boolean get() = hasWorkspace && agentFileToolsEnabled && !plainChat
}
