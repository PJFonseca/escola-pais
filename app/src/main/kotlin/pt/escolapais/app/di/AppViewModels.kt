package pt.escolapais.app.di

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Obtém um ViewModel construído com as [AppDependencies] atuais.
 * [activityScoped] = partilhado por toda a atividade (seleção de educando, caixa de mensagens).
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    activityScoped: Boolean = false,
    crossinline create: (AppDependencies) -> VM,
): VM {
    val deps = LocalAppDependencies.current
    val owner: ViewModelStoreOwner = if (activityScoped) {
        findActivity(LocalContext.current) ?: checkNotNull(LocalViewModelStoreOwner.current)
    } else {
        checkNotNull(LocalViewModelStoreOwner.current)
    }
    return viewModel(
        viewModelStoreOwner = owner,
        key = key,
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T = create(deps) as T
        },
    )
}

fun findActivity(context: Context): ComponentActivity? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}
