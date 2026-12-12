package cz.natsu.accountant.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Rozpozná kódování: platné UTF-8 → UTF-8, jinak Windows-1250 (Excel v češtině). */
fun DebtCsvImport.decode(bytes: ByteArray, encoding: DebtCsvImport.Encoding): String {
    val text = when (encoding) {
        DebtCsvImport.Encoding.UTF8 -> String(bytes, Charsets.UTF_8)
        DebtCsvImport.Encoding.CP1250 -> String(bytes, Charset.forName("windows-1250"))
        DebtCsvImport.Encoding.AUTO -> try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1250"))
        }
    }
    return text.removePrefix("﻿")
}
