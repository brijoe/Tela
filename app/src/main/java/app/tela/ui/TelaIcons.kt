package app.tela.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 图标统一用 SVG path 描述，构建期不需要额外图标依赖，也方便和设计稿对齐。
 */
private fun vector(name: String, filled: Boolean, vararg paths: String): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    paths.forEach { d ->
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            fill = if (filled) SolidColor(Color.White) else null,
            stroke = if (filled) null else SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

object TelaIcons {

    val Back by lazy { vector("back", false, "M15 5l-7 7 7 7") }
    val ChevronDown by lazy { vector("chevronDown", false, "M7 10l5 5 5-5") }
    val ChevronUp by lazy { vector("chevronUp", false, "M6 14l6-6 6 6") }
    val ChevronLeft by lazy { vector("chevronLeft", false, "M14 6l-6 6 6 6") }
    val ChevronRight by lazy { vector("chevronRight", false, "M10 6l6 6-6 6") }

    val Home by lazy {
        vector("home", false, "M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-5v-6h-4v6H5a1 1 0 0 1-1-1z")
    }
    val Menu by lazy { vector("menu", false, "M5 7h14M5 12h14M5 17h14") }
    val Power by lazy {
        vector("power", false, "M12 3v9", "M6.6 6.6a8 8 0 1 0 10.8 0")
    }
    val Keyboard by lazy {
        vector(
            "keyboard", false,
            "M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z",
            "M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10",
        )
    }
    val Cast by lazy {
        vector(
            "cast", true,
            "M1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7z" +
                "m0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11zm20-7H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2z",
        )
    }
    val Settings by lazy {
        vector(
            "settings", true,
            "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61" +
                "l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54" +
                "c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94" +
                "l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94" +
                "s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96" +
                "c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54" +
                "c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61" +
                "l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z",
        )
    }
    val Play by lazy { vector("play", true, "M8 5v14l11-7z") }
    val Pause by lazy { vector("pause", true, "M7 5h3.6v14H7zM13.4 5H17v14h-3.6z") }
    val Stop by lazy {
        vector("stop", true, "M7 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z")
    }

    val VolumeUp by lazy {
        vector(
            "volumeUp", false,
            "M4 9.5h3.2L12 5.5v13L7.2 14.5H4z",
            "M16 9.2a4 4 0 0 1 0 5.6",
            "M18.6 6.4a8 8 0 0 1 0 11.2",
        )
    }
    val VolumeDown by lazy {
        vector("volumeDown", false, "M4 9.5h3.2L12 5.5v13L7.2 14.5H4z", "M16 9.2a4 4 0 0 1 0 5.6")
    }
    val Mute by lazy {
        vector("mute", false, "M4 9.5h3.2L12 5.5v13L7.2 14.5H4z", "M16 9.5l4 5M20 9.5l-4 5")
    }
    val Rotate by lazy {
        vector(
            "rotate", false,
            "M8 2.5h7a2 2 0 0 1 2 2v15a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-15a2 2 0 0 1 2-2z",
            "M2 8a7 7 0 0 0 2 5",
        )
    }
    val Fullscreen by lazy {
        vector("fullscreen", false, "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    }
    val ExitFullscreen by lazy {
        vector("exitFullscreen", false, "M4 9h5V4M20 9h-5V4M4 15h5v5M20 15h-5v5")
    }
    val Camera by lazy {
        vector(
            "camera", false,
            "M3 7h4l2-2h6l2 2h4v12H3z",
            "M12 9.4a3.4 3.4 0 1 0 0 6.8 3.4 3.4 0 0 0 0-6.8z",
        )
    }
    val Search by lazy {
        vector("search", false, "M11 4.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13z", "M16 16l4 4")
    }
    val Refresh by lazy {
        vector("refresh", false, "M20 11a8 8 0 1 0-2.3 5.7", "M20 5v6h-6")
    }
    val Plus by lazy { vector("plus", false, "M12 5v14M5 12h14") }
    val Minus by lazy { vector("minus", false, "M5 12h14") }
    val More by lazy { vector("more", true, "M5 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM19 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z") }
    val Check by lazy { vector("check", false, "M5 12.5l4.5 4.5L19 7") }
    val Close by lazy { vector("close", false, "M6 6l12 12M18 6L6 18") }
    val Info by lazy {
        vector("info", false, "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z", "M12 8h.01M11 12h1v5h1")
    }
    val Trash by lazy { vector("trash", false, "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13") }
    val Tv by lazy {
        vector("tv", false, "M3 4h18v12H3z", "M8 20h8M12 16v4")
    }
    val Apps by lazy {
        vector(
            "apps", false,
            "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z",
        )
    }
    val Remote by lazy {
        vector(
            "remote", false,
            "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
            "M12 9.5a2 2 0 1 0 0 4 2 2 0 0 0 0-4z",
            "M10.5 16h3",
        )
    }
    val External by lazy {
        vector("external", false, "M14 4h6v6", "M20 4l-9 9", "M18 13v5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h5")
    }
    val Copy by lazy {
        vector("copy", false, "M9 9h9a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1z", "M5 15V5a1 1 0 0 1 1-1h9")
    }
}
