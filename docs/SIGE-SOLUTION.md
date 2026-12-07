# Solução Final: Conector SIGE com Cloudflare

## Situação Atual

O conector SIGE (entradas/saídas e saldo do cartão) foi atualizado com:
1. User-Agent `Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7 Build/TQ3A.230901.001)`
2. OkHttpClient customizado com ConnectionSpec MODERN_TLS
3. Fallback com User-Agent de navegador mobile

### O Problema Real

O Cloudflare do Inovar usa **TLS fingerprinting** para bloquear clientes não-oficiais:
- Analisa cipher suites, TLS extensions, HTTP/2 settings
- Compara com fingerprints conhecidos da app oficial (.NET MAUI)
- Bloqueia mesmo com User-Agent correto

### Estado Atual

A funcionalidade SIGE aparece como **"não disponível"** (`NotAvailableAtSchool`) quando o Cloudflare bloqueia os pedidos.

## Soluções Possíveis

### 1. Usar App Oficial SIGE (Recomendada)

Se a app oficial SIGE estiver instalada no dispositivo, pode-se:
- Usar `Intent` para abrir a app e pedir dados
- Ou usar ContentProvider se disponível na app oficial

**Vantagens:**
- Funcionalidade imediata
- Não requer desenvolvimento adicional

**Inconvenientes:**
- Requer instalação de duas apps (escola-pais + SIGE)
- Limitação de compatibilidade futura

### 2. WebView-based Authentication

Implementar um fluxo de login usando WebView:
1. Activity específica para login via WebView
2. Captura dos tokens após autenticação
3. Uso dos tokens para acessar as APIs do SIGE

**Vantagens:**
- Funciona sem app oficial SIGE
- TLS fingerprint correto (Android System WebView)

**Inconvenientes:**
- Requer desenvolvimento adicional
- UX mais complexa (activity extra)
- Não funciona em background/sync

### 3. Proxy Server

Criar um servidor intermediário que:
1. Faz a autenticação com o Cloudflare usando WebView ou outro método
2. Repassa os dados para a app escola-pais

**Vantagens:**
- Funcionalidade transparente para o utilizador

**Inconvenientes:**
- Requer infraestrutura de servidor
- Custos operacionais
- Privacidade dos dados

## Implementação Recomendada: WebView-based Auth

### Arquitetura

```
[App Escola-Pais] --> [WebView Activity] --> [SIGE API]
                        ^              |
                        |--- tokens ---|
```

### Código Exemplo (Android)

```kotlin
class SigeAuthActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // Extrair tokens após login
                    val js = """
                        (function() {
                            return JSON.stringify({
                                token: localStorage.getItem('authToken') || sessionStorage.getItem('authToken'),
                                userId: localStorage.getItem('userId'),
                                sigeUrl: window.location.origin
                            });
                        })()
                    """
                    evaluateJavascript(js) { result ->
                        // Processar resultado e guardar tokens
                    }
                }
            }
        }
        
        setContentView(webView)
        webView.loadUrl("https://schoolapp.inovarmais.com/")
    }
}
```

### Próximos Passos

1. Criar Activity específica para autenticação SIGE via WebView
2. Implementar captura e armazenamento de tokens
3. Modificar `SigeSchoolAppClient` para usar os tokens obtidos
4. Adicionar UI para indicar quando a app oficial SIGE não está instalada

## Conclusão

A solução mais prática atualmente é **usar a app oficial SIGE** se estiver instalada no dispositivo.

Para uma solução completa, implementar o **WebView-based auth flow** é recomendado, mas requer desenvolvimento adicional na app Android.
