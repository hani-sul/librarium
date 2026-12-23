package com.hanisul.librarium.data

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Four shelves of three. Every shelf slides on its own, so a book has a shelf and a place in that shelf's run of threes. */
const val SHELVES = 4
const val PER_SHELF = 3
const val PER_PAGE = SHELVES * PER_SHELF
fun shelfOf(index: Int) = index % PER_PAGE / PER_SHELF
fun pageOf(index: Int) = index / PER_PAGE

/** How many threes the shelf holds; an empty shelf still has one. */
fun pagesOn(shelf: Int, books: Int): Int = ((books - shelf * PER_SHELF + PER_PAGE - 1) / PER_PAGE).coerceAtLeast(1)

/** Number of cover designs. */
const val COVERS = 15

fun List<Book>.sortedFor(sort: Sort): List<Book> = when (sort) {
    Sort.ADDED -> sortedBy { it.addedAt }
    Sort.RECENT -> sortedWith(compareByDescending<Book> { it.lastReadAt != null }.thenByDescending { it.lastReadAt ?: it.addedAt })
    Sort.NAME -> Collator.getInstance(Locale.forLanguageTag("ar")).let { c -> sortedWith { a, b -> c.compare(a.title, b.title) } }
}

/** Picks a cover for a new book placed at [index], unlike the books beside, above and below it. */
fun pickCover(shelved: List<Book>, index: Int): Int {
    fun at(i: Int) = shelved.getOrNull(if (i < index) i else i - 1)?.takeIf { i >= 0 && i != index && i / PER_PAGE == index / PER_PAGE }?.cover
    val near = listOfNotNull(
        if (index % 3 != 0) at(index - 1) else null,
        if (index % 3 != 2) at(index + 1) else null,
        at(index - 3), at(index + 3),
        // Diagonals and the previous row's end matter less, but variety looks better.
    ).toSet()
    val recent = (1..5).mapNotNull { shelved.getOrNull(index - it)?.cover }
    return (0 until COVERS).filter { it !in near }
        .minBy { c -> recent.count { it == c } * 100 + shelved.count { it.cover == c } * 10 + c }
}

private val marks = Regex("[\\p{Mn}\\u0640\\u200c-\\u200f]")

/** Search form of a name: no diacritics, hamzas, or ة/ه and ى/ي differences. */
fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
    .replace(marks, "")
    .map { when (it) { 'ٱ' -> 'ا'; 'ة' -> 'ه'; 'ى', 'ی' -> 'ي'; 'ک' -> 'ك'; else -> it } }
    .filter { it != 'ء' }
    .joinToString("").lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

fun List<Book>.matching(query: String): List<Book> {
    val q = fold(query)
    return if (q.isEmpty()) emptyList() else filter { q in fold(it.title) }
}

fun isRtl(text: String): Boolean {
    for (c in text) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        else -> Unit
    }
    return false
}

/** How many letters are written from the right, and how many from the left. */
fun letters(text: String): Pair<Int, Int> {
    var right = 0
    var left = 0
    for (c in text) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> right++
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> left++
        else -> Unit
    }
    return right to left
}
