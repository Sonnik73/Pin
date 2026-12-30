package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntRect

internal fun distantOpacity(opacity: Float) = opacity * .91f
internal fun subjectOpacity(opacity: Float) = opacity + minOf(opacity * .13f, (1f - opacity) * .8f)

/**
 * Контуры в пикселях исходного рисунка. У панорам две половины с одним сюжетом.
 * Начало ночного среза находится на 3 пикселя ниже начала самого рисунка.
 * При смене размера трансформируем контуры вместе с кадром, включая обрезку слева.
 */
internal class WallpaperLayers(scene: Panorama?, frame: IntRect, dark: Boolean) {
    private val subject: Path
    private val front: Path

    init {
        val artwork = when (scene) {
            null -> city
            Panorama.LAKE -> lake
            Panorama.TOWN -> town
            Panorama.SKETCH -> sketch
            Panorama.CLOUDS -> clouds
            Panorama.WAVES -> waves
        }
        val scaleY = frame.height / if (scene == null) 887f else 441f
        val shift = if (scene != null && dark) 3f else 0f
        val origin = Offset(frame.left.toFloat(), frame.top - shift * scaleY)
        val matrix = Matrix().apply { scale(frame.width / 1774f, scaleY) }
        fun mapped(path: Path) = Path().apply {
            addPath(path)
            transform(matrix)
            translate(origin)
        }
        subject = mapped(artwork.subjectPath)
        front = mapped(artwork.frontPath)
    }

    /**
     * Дальний план непрерывен под двумя другими слоями. Если вырезать все три
     * по контуру, сглаживание Skia оставляет полупрозрачный шов. При наложении
     * той же картинки добираем только разницу до нужной непрозрачности (SrcOver).
     */
    fun artwork(scope: DrawScope, opacity: Float, paint: DrawScope.(Float) -> Unit) {
        val base = distantOpacity(opacity)
        val focus = subjectOpacity(opacity)
        scope.paint(base)
        main(scope) { paint((focus - base) / (1f - base)) }
        foreground(scope) { paint((opacity - base) / (1f - base)) }
    }

    // После сглаживания граница дальнего и основного планов практически
    // неподвижна. По краю переднего плана смещение ближе к половине полного.
    var shift = Offset.Zero
    private inline fun DrawScope.clipFront(operation: ClipOp, draw: DrawScope.() -> Unit) {
        if (shift == Offset.Zero) return clipPath(front, operation, draw)
        val delta = shift * .45f
        translate(delta.x, delta.y) {
            clipPath(front, operation) { translate(-delta.x, -delta.y, draw) }
        }
    }

    // Ближние силуэты перекрывают основные, дальний план занимает всё оставшееся место.
    fun distant(scope: DrawScope, draw: DrawScope.() -> Unit) = with(scope) {
        clipFront(ClipOp.Difference) { clipPath(subject, ClipOp.Difference, draw) }
    }

    fun main(scope: DrawScope, draw: DrawScope.() -> Unit) = with(scope) {
        clipFront(ClipOp.Difference) { clipPath(subject, block = draw) }
    }

    fun foreground(scope: DrawScope, draw: DrawScope.() -> Unit) = scope.clipFront(ClipOp.Intersect, draw)
}

// Разбираем контуры один раз для выбранной сцены. Окна и анимация получают
// собственные копии, поэтому изменение размера окна не сдвигает другие рисунки.
private class Silhouettes(subject: String, front: String) {
    val subjectPath by lazy { PathParser().parsePathString(subject).toPath() }
    val frontPath by lazy { PathParser().parsePathString(front).toPath() }
}

// Два ряда высоток. Береговые павильоны и отражения лежат перед ними.
private val city = Silhouettes(
    subject = """
        M82 682 V500 L134 448 V558 H166 V411 L183 379 200 368 V314 H204 V364 L211 361
        V283 H214 V361 L218 359 V454 L230 465 V524 H259 V421 L296 457 323 485 V588
        H377 L396 594 V637 H425 V654 L448 665 V686 H82 Z
        M1017 686 V616 H1067 V508 L1101 485 V454 H1103 V485 H1107 V561 L1149 562
        V641 H1167 V525 L1171 524 V515 L1216 504 V398 L1254 371 1277 394 V465 H1301
        V548 L1329 546 V360 L1333 357 V345 L1352 337 V307 H1354 V336 L1373 327 V335
        H1377 V401 L1397 410 V548 L1469 222 1487 215 V167 H1490 V74 H1492 V167
        H1495 V212 L1508 207 1570 510 V445 L1586 441 V393 L1618 370 V349 H1620 V303
        H1622 V349 H1624 V495 L1634 515 V630 H1643 V480 L1661 479 V423 L1720 375
        V437 H1726 V500 H1755 V558 H1774 V686 Z
    """,
    front = """
        M0 548 H36 L59 563 V609 H106 L144 615 169 626 V589 L263 547 284 651 H332
        V680 H526 V685 H851 V680 H1043 V669 H1073 L1081 644 1165 619 H1184 V669
        H1215 L1246 565 1294 548 1326 546 V626 L1398 614 H1481 V667 H1492 V554
        L1520 538 1592 573 V628 H1655 V587 H1736 V665 H1766 V680 H1774 V890 H0 Z
    """,
)

// Кот в шарфе и домик. Настил, сваи и прибрежные камни на первом плане.
private val lake = Silhouettes(
    subject = """
        M1090 372 C1046 373 1051 331 1073 342 Q1079 346 1074 352
        C1066 339 1053 365 1086 365 Q1083 345 1102 331 L1110 318
        Q1095 332 1073 326 L1089 320 1108 315 Q1083 317 1073 308 L1111 313
        L1112 287 1118 293 1125 293 1131 287 1134 305 1128 314 Q1134 330 1125 345
        L1128 372 Z
        M1412 278 L1457 242 1497 247 V235 H1512 V249 L1528 251 1568 278 V282
        H1558 V314 L1500 317 1424 322 V279 L1414 283 Z
    """,
    front = """
        M1051 372 L1346 371 V347 H1362 V371 H1367 V345 H1382 V371 H1386 V376
        H1382 V386 L1483 391 V399 L1382 405 V445 H1367 V404 H1362 V445 H1345
        V392 H1287 L1271 402 V445 H1258 V409 L1246 416 V445 H1232 V390 H1128
        V445 H1116 V390 L1098 397 V445 H1085 V398 L1073 392 V445 H1062 V390
        H1058 V378 H1051 Z
        M1360 445 Q1407 423 1432 426 Q1476 401 1517 414 Q1565 381 1628 394
        Q1660 316 1774 310 V445 Z
    """,
)

// Кот на черепице. Ближний фасад с фонарём закрывает часть крыши.
private val town = Silhouettes(
    subject = """
        M1012 445 L1045 424 1051 417 1107 376 1112 365 1147 332 Q1145 314 1159 314
        H1173 Q1164 279 1171 246 Q1148 239 1163 200 L1175 211 H1183 L1189 199
        Q1213 234 1189 244 C1207 240 1226 226 1239 233 L1229 243 1194 246
        Q1223 242 1233 249 L1219 257 1190 249 C1197 267 1225 274 1220 307
        C1249 308 1216 255 1252 255 Q1265 254 1262 267 C1235 256 1258 306 1230 315
        L1497 316 V445 Z
    """,
    front = """
        M1464 445 L1481 417 1493 405 V310 Q1479 308 1478 294 L1470 292 1471 280
        L1510 255 V221 Q1505 181 1453 190 L1448 202 1460 208 1481 230 1463 273
        L1447 292 1430 273 1412 230 1434 207 1444 202 V191 Q1420 183 1440 170
        Q1456 166 1456 184 Q1494 178 1510 206 V189 L1523 150 1536 184 L1555 152
        L1587 144 V92 L1580 90 V77 L1601 71 V40 H1621 V64 H1626 V33 H1647 V65
        L1671 69 V84 H1665 V106 L1702 81 1728 47 Q1716 32 1732 23 Q1748 31 1737 46
        L1755 69 1774 75 V445 Z
    """,
)

// Кот и самолётик на бумаге. Стойки и перекладины забора оставляют просветы.
private val sketch = Silhouettes(
    subject = """
        M1088 301 C1013 310 1037 238 1062 257 Q1069 265 1063 271
        C1047 243 1036 300 1083 292 Q1074 263 1106 227 Q1093 244 1070 243
        L1099 226 Q1081 233 1065 227 Q1083 214 1105 219 Q1087 207 1087 180
        L1100 185 1110 181 1113 168 Q1157 192 1132 219 Q1141 248 1133 288
        L1138 299 Z
        M1349 37 L1435 25 1383 64 1375 57 1362 64 1364 45 Z
    """,
    front = """
        M868 446 L1073 365 V303 L1142 300 V337 L1294 369 V344 H1318 V374
        L1502 407 V386 L1522 388 V413 L1664 446 H1585 L1522 431 V446 H1502
        V427 L1318 394 V446 H1294 V389 L1142 358 V446 H1073 V387 L928 446 Z
    """,
)

// Воздушный шар с корзиной. Через промежутки между стропами видно небо.
private val clouds = Silhouettes(
    subject = """
        M1052 214 C944 140 997 9 1136 10 C1276 10 1314 142 1211 214
        Q1134 250 1052 214 Z
        M1051 212 L1056 214 1090 325 H1085 Z M1080 224 L1085 225 1104 319 H1099 Z
        M1183 225 L1188 223 1168 325 H1163 Z M1207 214 L1212 212 1176 325 H1171 Z
        M1081 323 L1096 322 1105 310 Q1096 289 1110 270 L1114 252 Q1121 251 1130 264
        H1144 Q1158 249 1162 254 L1165 278 Q1169 295 1164 302
        Q1185 285 1202 292 L1238 296 1220 308 1235 311 Q1223 327 1194 313
        L1182 307 1160 315 1162 323 H1180 Q1192 326 1181 337
        C1179 380 1175 387 1131 387 C1085 387 1084 381 1080 337 Q1071 328 1081 323 Z
    """,
    front = """
        M0 399 C253 318 264 340 597 418 L710 432 Q896 363 1070 421 L1174 437
        Q1331 393 1429 385 C1363 383 1407 300 1458 321 C1497 335 1500 385 1449 385
        L1518 383 Q1499 343 1549 345 Q1588 351 1571 387 L1644 379 1648 332
        C1532 385 1499 255 1595 241 C1613 178 1710 177 1735 239
        Q1770 249 1774 285 Q1774 353 1676 332 L1679 378 Q1734 377 1774 388 V445 H0 Z
    """,
)

// Кот и солнечный диск. Спереди остаётся только ближайшая волна.
private val waves = Silhouettes(
    subject = """
        M1119 350 C1082 350 1091 316 1107 328 Q1111 334 1105 337
        C1110 320 1080 340 1119 345 Q1116 326 1137 307 Q1114 319 1102 312
        L1108 310 1101 304 1120 307 1139 301 Q1134 296 1140 274 L1145 282 1150 281
        L1153 274 1155 282 Q1170 298 1153 301 Q1155 334 1153 344 Q1160 347 1155 349 Z
        M1542 192 C1542 139 1622 139 1622 192 C1622 245 1542 245 1542 192 Z
    """,
    front = """
        M0 370 C292 309 452 444 688 437 C850 434 987 343 1163 348
        C1333 347 1455 427 1648 445 H0 Z
    """,
)
