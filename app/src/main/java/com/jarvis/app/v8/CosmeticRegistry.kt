package com.jarvis.app.v8

/**
 * v8.0: единый реестр скинов Бипа и стилей неоновой рамки. UI и менеджеры читают описания отсюда,
 * поэтому новые (парные, кастомные, эксклюзивные) элементы добавляются одной строкой, без правки экранов.
 *
 * isDefault   — доступно всем с начала;
 * isExclusive — выдаётся только профилем/событием (не открывается опытом);
 * paired      — парная рамка для двух профилей (partnerId), в этой версии только заготовка.
 */
object CosmeticRegistry {
    data class SkinDef(
        val id: String,
        val title: String,
        val blurb: String,
        val minLevel: Int,
        val isDefault: Boolean = false,
        val isExclusive: Boolean = false
    )

    data class FrameDef(
        val id: String,
        val title: String,
        val isDefault: Boolean = false,
        val isExclusive: Boolean = false,
        val paired: Boolean = false
    )

    val skins: List<SkinDef> = listOf(
        SkinDef("cyber", "Cyber Core", "Тёмное стекло, неоновый ободок, светящиеся глаза", 1, isDefault = true),
        SkinDef("pixel", "Pixel Eyes", "8-битные пиксельные глаза и квадратная анимация", 2),
        SkinDef("classic", "Classic Pip", "Круглый контрастный корпус и большие мультяшные глаза", 3),
        SkinDef("glitch", "Glitch / Void", "Чёрно-алый шар, глитчи, сканлайны, хищный прищур", 4),
        SkinDef("ghost", "Ghost Glass", "Почти прозрачное матовое стекло и тонкие контуры глаз", 5)
    )

    /** Идентификаторы совпадают со стилями EdgeLight (glowStyleNotify / glowStyleCall). */
    val frames: List<FrameDef> = listOf(
        FrameDef("rainbow", "Классическая радуга", isDefault = true),
        FrameDef("eq", "Голосовой эквалайзер", isDefault = true),
        FrameDef("lightning", "Электро-разряды"),
        FrameDef("cyber", "Кибер-неон"),
        FrameDef("plasma", "Жидкая плазма"),
        FrameDef("glitch", "Глитч / матрица"),
        FrameDef("heartbeat", "Двойной пульс"),
        FrameDef("comet", "Звёздный след")
    )

    fun skin(id: String?): SkinDef = skins.firstOrNull { it.id == id } ?: skins.first { it.isDefault }
    fun frame(id: String?): FrameDef = frames.firstOrNull { it.id == id } ?: frames.first { it.isDefault }

    /** Доступность: обычные — по уровню Бипа / всегда, эксклюзивные — только если id выдан профилем. */
    fun skinAvailable(def: SkinDef, level: Int, grantedExclusive: Set<String>): Boolean =
        if (def.isExclusive) def.id in grantedExclusive else def.isDefault || level >= def.minLevel

    fun frameAvailable(def: FrameDef, grantedExclusive: Set<String>): Boolean =
        if (def.isExclusive) def.id in grantedExclusive else true
}
