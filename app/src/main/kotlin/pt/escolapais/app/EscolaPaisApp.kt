package pt.escolapais.app

import android.app.Application

class EscolaPaisApp : Application() {
    /** Injeção de dependências manual (sem Hilt). Acesso: `(application as EscolaPaisApp).container`. */
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}
