package com.sodecompiler.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

object CodeHighlighter {

    private val keywordColor = Color(0xFFFF7B72)
    private val typeColor = Color(0xFF79C0FF)
    private val stringColor = Color(0xFFA5D6FF)
    private val commentColor = Color(0xFF8B949E)
    private val numberColor = Color(0xFFD2A8FF)
    private val preprocColor = Color(0xFFFFA657)

    private val keywords = setOf(
        "if", "else", "for", "while", "do", "switch", "case", "default",
        "break", "continue", "return", "goto", "sizeof", "typedef",
        "struct", "union", "enum", "const", "volatile", "static", "extern",
        "register", "inline", "NULL", "true", "false",
    )

    private val types = setOf(
        "void", "char", "short", "int", "long", "float", "double", "signed", "unsigned", "bool",
        "size_t", "ssize_t", "int8_t", "int16_t", "int32_t", "int64_t",
        "uint8_t", "uint16_t", "uint32_t", "uint64_t", "uintptr_t", "intptr_t",
        "byte", "ushort", "uint", "ulong", "undefined", "undefined1", "undefined2",
        "undefined4", "undefined8", "code", "pointer",
    )

    private val tokenRegex = Regex(
        """(//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|^\s*#\w+|\b0x[0-9a-fA-F]+[uUlL]*\b|\b\d+[uUlL]*\b|\b[A-Za-z_]\w*\b)""",
        RegexOption.MULTILINE,
    )

    fun highlight(line: String): AnnotatedString {
        if (line.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            append(line)
            for (match in tokenRegex.findAll(line)) {
                val token = match.value
                val start = match.range.first
                val end = match.range.last + 1
                val style = when {
                    token.startsWith("//") || token.startsWith("/*") -> SpanStyle(color = commentColor)
                    token.startsWith("\"") || token.startsWith("'") -> SpanStyle(color = stringColor)
                    token.trimStart().startsWith("#") -> SpanStyle(color = preprocColor, fontWeight = FontWeight.Medium)
                    token.startsWith("0x") || token[0].isDigit() -> SpanStyle(color = numberColor)
                    token in keywords -> SpanStyle(color = keywordColor, fontWeight = FontWeight.Medium)
                    token in types -> SpanStyle(color = typeColor)
                    else -> null
                }
                if (style != null) {
                    addStyle(style, start, end)
                }
            }
        }
    }
}
