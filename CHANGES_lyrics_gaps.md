# Перемычки и перенос строк
- Единая модель: lyrics/LyricDisplayItems.kt (buildLyricDisplayItems).
- Пороги: интро >= 4.5 с, проигрыш и аутро >= 5 с от оценённого конца вокала.
- Заглушки (пустые, ♪, ..., [instrumental]) не показываются в плеере.
- LyricWord.endMs: хвостовой тег Enhanced LRC.
- Перенос длинных повторов с дефисом, LineHeightStyle.Trim.None.
