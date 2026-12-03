package com.whitemap.app.data

/**
 * 地図のペンの色。白い紙に合う、落ち着いた色だけを用意する。
 * 値は「何度も通った道（いちばん濃いところ）」の色（ARGB）。1 回だけの道はこれを白に寄せて薄く描く。
 */
object PenColors {
    class Pen(val name: String, val argb: Int)

    val INK = Pen("墨", 0xFF000000.toInt())

    val all: List<Pen> = listOf(
        INK,
        Pen("藍", 0xFF1F3F73.toInt()),
        Pen("朱", 0xFFB8402A.toInt()),
        Pen("深緑", 0xFF1F5C3D.toInt()),
        Pen("茶", 0xFF6E4527.toInt()),
        Pen("紫", 0xFF5A3A7E.toInt()),
        Pen("臙脂", 0xFF7A2236.toInt()),
    )

    /** 色の名前。一覧にない色（今後変えた場合など）は null。 */
    fun nameOf(argb: Int): String? = all.firstOrNull { it.argb == argb }?.name
}
