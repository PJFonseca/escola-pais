# Solução Alternativa: Usar WebView

## Problema

O Cloudflare bloqueia pedidos diretos ao `api/schoolapp/token` com 403, independentemente do User-Agent.

## Solução

Usar um **WebView** para fazer a autenticação, já que o Android System WebView tem a TLS fingerprint correta.

## Implementação

A solução requer:
1. Uma Activity/Fragment específico para login via WebView
2. Captura dos cookies/tokens após autenticação
3. Uso dos tokens para acessar as APIs do SIGE

### Código Exemplo (Android-specific)

```kotlin
class SigeWebViewAuthActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // Extrair tokens do localStorage/cookies
                }
            }
        }
        
        setContentView(webView)
        webView.loadUrl("https://schoolapp.inovarmais.com/")
    }
    
    private fun extractTokens(): Pair<String, String> {
        val js = """
            (function() {
                return JSON.stringify({
                    token: localStorage.getItem('authToken') || sessionStorage.getItem('authToken'),
                    url: window.location.origin
                });
            })()
        """
        // Executar JS e capturar resultado
    }
}
```

### Desvantagens

1. Requer interação do usuário ( WebView na UI)
2. Não funciona em background/sync
3. Complexidade adicional no código Android

## Recomendação

Para uma solução estável, a melhor opção é:
1. **App oficial SIGE instalada** + ContentProvider integration
2. Ou **WebView-based auth** para autenticação interativa
