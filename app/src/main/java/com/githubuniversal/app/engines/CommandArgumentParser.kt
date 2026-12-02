package com.githubuniversal.app.engines

object CommandArgumentParser {
    fun parse(raw: String): List<String> {
        require(raw.length <= 8192) { "Los parámetros superan el límite permitido." }
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var tokenStarted = false

        fun finishToken() {
            if (!tokenStarted) return
            require(current.length <= 1024) { "Un parámetro supera el límite permitido." }
            result += current.toString()
            current.clear()
            tokenStarted = false
            require(result.size <= 20) { "Se permiten como máximo 20 parámetros." }
        }

        raw.forEach { char ->
            if (escaped) {
                current.append(char)
                tokenStarted = true
                escaped = false
            } else if (char == '\\') {
                escaped = true
                tokenStarted = true
            } else if (quote != null) {
                if (char == quote) quote = null else current.append(char)
                tokenStarted = true
            } else {
                when {
                    char == '"' || char == '\'' -> {
                        quote = char
                        tokenStarted = true
                    }
                    char.isWhitespace() -> finishToken()
                    char == '\u0000' -> throw IllegalArgumentException("Los parámetros no pueden contener caracteres nulos.")
                    else -> {
                        current.append(char)
                        tokenStarted = true
                    }
                }
            }
        }
        require(!escaped) { "Falta un carácter después de la barra invertida final." }
        require(quote == null) { "Hay comillas sin cerrar en los parámetros." }
        finishToken()
        return result
    }
}
