package pt.escolapais.app

import android.app.Activity
import android.content.Context

/**
 * Modo de demonstração: a app mostra educandos fictícios, sem rede e sem tocar nos dados reais.
 * Guardado à parte das preferências normais (que o modo demo não usa).
 */
object DemoMode {
    private const val FILE = "escolapais_ui"
    private const val KEY = "demo"

    fun isOn(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Liga/desliga e reinicia a atividade para trocar de dependências. */
    fun set(activity: Activity, on: Boolean) {
        activity.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).commit()
        activity.recreate()
    }
}
