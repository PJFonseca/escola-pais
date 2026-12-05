package pt.escolapais.app.ui.common

import androidx.annotation.StringRes
import pt.escolapais.app.R
import pt.escolapais.core.model.Source

/** Nome curto da origem para o chip: "SIGA · Câmara", "Inovar · Escola". */
@StringRes
fun Source.labelRes(): Int = when (this) {
    Source.SIGA -> R.string.source_siga
    Source.INOVAR -> R.string.source_inovar
}

/** "portal da câmara" / "portal da escola". */
@StringRes
fun Source.portalRes(): Int = when (this) {
    Source.SIGA -> R.string.portal_siga
    Source.INOVAR -> R.string.portal_inovar
}

@StringRes
fun Source.explainRes(): Int = when (this) {
    Source.SIGA -> R.string.source_siga_explain
    Source.INOVAR -> R.string.source_inovar_explain
}
