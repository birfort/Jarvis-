package com.jarvis.app.player

import kotlin.random.Random

/**
 * Заранее перемешанный порядок индексов очереди (Фишер–Йейтс). Всё, что стоит в порядке до текущего,
 * и есть история переходов: «Назад → Вперёд» возвращает те же треки.
 */
class ShuffleQueue {
    private val order = ArrayList<Int>()
    val size: Int get() = order.size

    fun toArray(): IntArray = order.toIntArray()

    /** Новый порядок, [current] — первый. */
    fun reset(count: Int, current: Int) {
        val a = IntArray(count) { it }
        for (i in a.lastIndex downTo 1) {
            val j = Random.nextInt(i + 1)
            val t = a[i]; a[i] = a[j]; a[j] = t
        }
        order.clear()
        a.forEach { order.add(it) }
        if (order.remove(current)) order.add(0, current)
    }

    /** В очередь вставили [n] треков с позиции [at]. Пройденное не меняется. */
    fun insert(at: Int, n: Int, current: Int, playNext: Boolean) {
        for (i in order.indices) if (order[i] >= at) order[i] += n
        for (k in 0 until n) {
            val after = order.indexOf(current) + 1
            val pos = if (playNext) (after + k).coerceAtMost(order.size) else Random.nextInt(after, order.size + 1)
            order.add(pos, at + k)
        }
    }

    /** Ручной выбор трека: он становится следующим после [current], «Назад» вернёт на прежний. */
    fun jump(current: Int, target: Int) {
        if (current == target || !order.remove(target)) return
        order.add(order.indexOf(current) + 1, target)
    }

    fun after(current: Int): List<Int> = order.drop(order.indexOf(current) + 1)
}
