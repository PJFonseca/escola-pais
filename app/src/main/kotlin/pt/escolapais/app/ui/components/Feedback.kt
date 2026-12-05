package pt.escolapais.app.ui.components

import androidx.compose.runtime.compositionLocalOf

/** Mostra uma confirmação curta (snackbar), p.ex. "Referência copiada". Fornecido pelo ecrã principal. */
val LocalShowMessage = compositionLocalOf<(String) -> Unit> { {} }
