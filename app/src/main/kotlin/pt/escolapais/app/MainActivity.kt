package pt.escolapais.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pt.escolapais.app.demo.DemoDependencies
import pt.escolapais.app.di.AppDependencies
import pt.escolapais.app.ui.navigation.AppRoot

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        // Só há logins quando o utilizador abre a app (o processo também arranca para o widget e lembretes).
        val demo = DemoMode.isOn(this) || (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false))
        if (!demo) (application as EscolaPaisApp).container.ensureRestored()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Modo demonstração: opção nas Definições/boas-vindas ou, em debug,: adb shell am start -n pt.escolapais.app/.MainActivity --ez demo true
        val demo = DemoMode.isOn(this) || (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false))
        val deps: AppDependencies = if (demo) DemoDependencies() else (application as EscolaPaisApp).container
        if (savedInstanceState == null) DeepLinks.handle(intent)
        setContent { AppRoot(deps) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLinks.handle(intent)
    }

    companion object {
        const val EXTRA_DEMO = "demo"
    }
}
