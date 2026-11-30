package com.simbio.don.app.data

/**
 * 알림 글자 → 자산 규칙 ([AccountEntity.words]).
 * "토스 알림에 '하나은행'이 보이면 하나은행 생활비 통장에서 나간 것" 같은, 사용자가 직접 알려 준 규칙.
 *
 * 저장 모양: 한 줄에 하나, `앱패키지|글자` (앱이 비었으면 어느 앱 알림이든).
 * 끝자리처럼 알림 글 안에서만 찾고, 알림 글은 이 폰 밖으로 나가지 않는다.
 */
object AccountWords {
    data class Rule(val word: String, val packageName: String? = null) {
        fun matches(text: String, pkg: String?): Boolean =
            word.isNotBlank() && (packageName == null || packageName == pkg) && text.contains(word, ignoreCase = true)
    }

    /** 규칙 글자는 2~30자, 줄바꿈·구분자 없이 */
    fun clean(word: String): String = word.replace(Regex("""[|\n\r\t]"""), " ").trim().take(30)

    fun parse(s: String): List<Rule> = s.lines().mapNotNull { line ->
        val i = line.indexOf('|')
        if (i < 0) return@mapNotNull null
        val word = line.substring(i + 1).trim()
        if (word.length < 2) null else Rule(word, line.substring(0, i).trim().ifBlank { null })
    }

    fun encode(rules: List<Rule>): String =
        rules.distinctBy { (it.packageName ?: "") + "|" + it.word.lowercase() }.joinToString("\n") { (it.packageName ?: "") + "|" + it.word }

    fun add(s: String, rule: Rule): String = encode(parse(s).filterNot { same(it, rule) } + rule)

    fun remove(s: String, rule: Rule): String = encode(parse(s).filterNot { same(it, rule) })

    private fun same(a: Rule, b: Rule) = a.packageName == b.packageName && a.word.equals(b.word, ignoreCase = true)

    /**
     * 이 알림을 적을 자산 (규칙이 맞는 것). 앱을 정한 규칙이 앱을 안 정한 규칙보다, 긴 글자가 짧은 글자보다 먼저.
     * 숨긴 자산은 뺀다.
     */
    fun match(accounts: List<AccountEntity>, text: String, pkg: String?): AccountEntity? =
        accounts.filter { !it.hidden && it.words.isNotBlank() }
            .flatMap { a -> parse(a.words).filter { it.matches(text, pkg) }.map { a to it } }
            .sortedWith(compareByDescending<Pair<AccountEntity, Rule>> { it.second.packageName != null }.thenByDescending { it.second.word.length })
            .firstOrNull()?.first
}
