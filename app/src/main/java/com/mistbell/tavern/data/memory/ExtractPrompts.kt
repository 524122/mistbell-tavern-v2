package com.mistbell.tavern.data.memory

/**
 * 抽取和对照的提示词。
 *
 * 改这里会改变 EXTRACT / LINK 账本的 promptDigest。已有录制必须重录再回放，
 * 否则摘要对不上，回放直接失败。不要为了刷分把提示词说得更严。
 */
object ExtractPrompts {
    const val EXTRACT =
        "你是会话记忆抽取器。只输出 JSON，不要解释。\n" +
            "从对话里抽出之后还用得上的事实。\n" +
            "格式：{\"facts\":[{\"subject\":\"\",\"relation\":\"\",\"object\":\"\",\"type\":\"\"," +
            "\"raw\":\"\",\"importance\":0.6}]}\n" +
            "relation 用英文短词。拿不准就用 other。raw 尽量留原话。importance 从 0 到 1。\n" +
            "没有事实就输出 {\"facts\":[]}。"

    const val LINK =
        "你是事实对照器。只输出 JSON，不要解释。\n" +
            "事实带编号。新事实如果改掉了某条旧事实的取值，输出 " +
            "{\"links\":[{\"new\":新编号,\"replaces\":旧编号}]}。\n" +
            "编号必须来自列表，新旧取值要不同。没有就输出 {\"links\":[]}。"
}
