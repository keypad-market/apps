package io.github.djmcc34.dogear

import android.content.Context
import io.github.djmcc34.shared.choose

fun chooseEncoding(context: Context, onChosen: (String) -> Unit) = choose(
    context, context.getString(R.string.encoding),
    (listOf(context.getString(R.string.encoding_auto) to "") + ENCODINGS.map { it.replace("windows", "Windows") to it })
        .map { (name, encoding) -> name to { onChosen(encoding) } },
)
