package app.tela.core.data

internal fun supportedTvText(value: String): Boolean =
    value.isNotBlank() && value.length <= 1024 && value.all {
        it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' '
    }
