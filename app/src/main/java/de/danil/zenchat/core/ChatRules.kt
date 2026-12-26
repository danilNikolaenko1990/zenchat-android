package de.danil.zenchat.core

/** A per-chat choice from the settings, each with its own lists of contacts and chats. */
enum class ChatRule(
    /** Chosen by person for private chats; the other rules are for groups only. */
    val forPeople: Boolean,
    val forChannels: Boolean,
) {
    HideMedia(forPeople = true, forChannels = true),
    HideForwards(forPeople = true, forChannels = true),
    HidePreviews(forPeople = true, forChannels = true),
    MuteMedia(forPeople = false, forChannels = true),
    /** Groups that stay visible when the chat filter is on; channels have their own tab. */
    ShowInList(forPeople = false, forChannels = false),
}

fun Settings.peopleOf(rule: ChatRule): List<Long> = when (rule) {
    ChatRule.HideMedia -> hideMediaFromUserIds
    ChatRule.HideForwards -> hideForwardsFromUserIds
    ChatRule.HidePreviews -> hidePreviewsFromUserIds
    ChatRule.MuteMedia, ChatRule.ShowInList -> emptyList()
}

fun Settings.chatsOf(rule: ChatRule): List<Long> = when (rule) {
    ChatRule.HideMedia -> hideMediaInChatIds
    ChatRule.HideForwards -> hideForwardsInChatIds
    ChatRule.HidePreviews -> hidePreviewsInChatIds
    ChatRule.MuteMedia -> muteMediaInChatIds
    ChatRule.ShowInList -> visibleGroupIds
}

fun Settings.withPeople(rule: ChatRule, ids: List<Long>): Settings = when (rule) {
    ChatRule.HideMedia -> copy(hideMediaFromUserIds = ids)
    ChatRule.HideForwards -> copy(hideForwardsFromUserIds = ids)
    ChatRule.HidePreviews -> copy(hidePreviewsFromUserIds = ids)
    ChatRule.MuteMedia, ChatRule.ShowInList -> this
}

fun Settings.withChats(rule: ChatRule, ids: List<Long>): Settings = when (rule) {
    ChatRule.HideMedia -> copy(hideMediaInChatIds = ids)
    ChatRule.HideForwards -> copy(hideForwardsInChatIds = ids)
    ChatRule.HidePreviews -> copy(hidePreviewsInChatIds = ids)
    ChatRule.MuteMedia -> copy(muteMediaInChatIds = ids)
    ChatRule.ShowInList -> copy(visibleGroupIds = ids)
}

/** Turns the rule on or off for people ([people]) or chats, keeping the rest of the list. */
fun Settings.choose(rule: ChatRule, people: Boolean, ids: Collection<Long>, on: Boolean): Settings {
    val old = if (people) peopleOf(rule) else chatsOf(rule)
    val new = if (on) (old + ids).distinct() else old - ids.toSet()
    return if (people) withPeople(rule, new) else withChats(rule, new)
}

/** The rules that make sense for a chat of this kind (for its menu). */
fun rulesFor(kind: ChatKind): List<ChatRule> = ChatRule.entries.filter {
    when (kind) {
        ChatKind.Private -> it.forPeople
        ChatKind.Group -> true
        ChatKind.Channel -> it.forChannels
    }
}

/** One line for a settings row: "Аня, Петя и ещё 3 · 2 группы · 1 канал", or [none] when nothing is chosen. */
fun chosenSummary(names: List<String>, groups: Int, channels: Int, none: String): String {
    val parts = mutableListOf<String>()
    if (names.isNotEmpty()) parts += names.take(2).joinToString(", ") + if (names.size > 2) " и ещё ${names.size - 2}" else ""
    if (groups > 0) parts += "$groups ${plural(groups.toLong(), "группа", "группы", "групп")}"
    if (channels > 0) parts += "$channels ${plural(channels.toLong(), "канал", "канала", "каналов")}"
    return if (parts.isEmpty()) none else parts.joinToString(" · ")
}
