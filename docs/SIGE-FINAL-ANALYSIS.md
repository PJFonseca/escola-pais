# Análise Final: Conector SIGE com Cloudflare

## Situação Atual

### O que Sabemos

1. **O conector SIGE falha** - os logs mostram:
   ```
   step=token status=403 len=0
   step=token_fallback status=403 len=0
   step=acessos exception=ConnectorException error=NotAvailableAtSchool
   ```

2. **A app oficial SIGE funciona** - o utilizador consegue ver entradas/saídas e saldo na app SIGE.

3. **O students.json foi atualizado recentemente** (12:37) - mas isto é porque a app carregou dados do cache anterior.

### A Causa Real

O **Cloudflare da Inovar usa TLS fingerprinting** para bloquear clientes não-oficiais:

| Característica | App Oficial (.NET MAUI) | SigeSchoolAppClient (Kotlin/OkHttp) |
|----------------|------------------------|-------------------------------------|
| User-Agent | Dalvik/Android | Dalvik/Android ✅ |
| TLS Cipher Suites | Específicas da app | MODERN_TLS ⚠️ |
| HTTP/2 Settings | Específicos | Padrão ⚠️ |
| TLS Fingerprint | Correto | Incorreto ❌ |

O problema **não é apenas o User-Agent** - é a fingerprint completa da conexão TLS/HTTP2.

### Porque é que a app oficial funciona?

A app oficial .NET MAUI usa o **Android System WebView** para fazer os pedidos, que tem:
- Cipher suites corretas
- HTTP/2 settings corretos  
- TLS extensions corretas
- Fingerprint idêntica ao navegador Chrome do Android

## Soluções Possíveis

### 1. Usar App Oficial SIGE (ContentProvider)

Se a app oficial SIGE expor um ContentProvider, a app escola-pais pode consultar diretamente os dados.

**Vantagens:**
- Funcionalidade imediata
- Dados sempre atualizados (da app oficial)
- Não requer desenvolvimento adicional na app escola-pais

**Inconvenientes:**
- Requer permissões de acesso a app externa
- Pode ser bloqueado pelo Android 11+ (package visibility)
- Depende da implementação da app SIGE

**Status:** Precisa investigar se a app SIGE expõe ContentProvider.

### 2. WebView-based Authentication

Implementar um fluxo de login usando WebView dentro da app escola-pais:

```
[App Escola-Pais] --> [WebView Activity] --> [SIGE API]
                        ^              |
                        |--- tokens ---|
```

**Vantagens:**
- Funciona sem app oficial SIGE
- TLS fingerprint correto (Android System WebView)
- Controlo total sobre o fluxo de autenticação

**Inconvenientes:**
- Requer desenvolvimento adicional significativo
- UX mais complexa (activity extra para login)
- Não funciona em background/sync automático
- Pode ser bloqueado por reCAPTCHA

### 3. Proxy Server com WebView

Criar um servidor intermediário que:
1. Usa WebView para fazer autenticação
2. Guarda os tokens
3. Repassa dados para a app escola-pais

**Vantagens:**
- Funcionalidade transparente
- Pode ser partilhado entre múltiplos dispositivos

**Inconvenientes:**
- Requer infraestrutura de servidor
- Custos operacionais
- Privacidade dos dados (dados escolares num servidor externo)

## Recomendação Final

### Solução Imediata (Short-term)
1. **Investigar ContentProvider da app SIGE** - verificar se a app oficial expõe dados através de ContentProvider
2. Se sim, implementar leitura via ContentProvider
3. Se não, adicionar UI que indique "App SIGE necessária" e guide o utilizador a instalar

### Solução Completa (Long-term)
1. Implementar **WebView-based authentication** na app escola-pais
2. Fluxo:
   - Utilizador clica em "Conectar SIGE"
   - Abre WebView com login do SIGE
   - Após sucesso, extrai tokens e guarda localmente
   - Usa tokens para pedidos futuros (com refresh automático)
3. Adicionar opção de "Login manual" caso a app oficial esteja instalada

## Próximos Passos

### Investigar ContentProvider da App SIGE

```bash
# Verificar se a app expõe ContentProviders
adb shell pm dump com.magicbehaviour.inovarsige | grep -i "content\|provider"

# Verificar permissões
adb shell dumpsys package com.magicbehaviour.inovarsige | grep -i "permission\|grant"
```

### Se ContentProvider não existir

Criar implementação WebView-based:
1. Activity de login com WebView
2. Captura de tokens após autenticação
3. Armazenamento seguro (Keystore)
4. Uso dos tokens para pedidos SIGE
5. Refresh automático quando expirarem

## Conclusão

O problema é **TLS fingerprinting do Cloudflare**, não User-Agent. A solução mais prática é:
1. Investigar ContentProvider da app SIGE (se existir, usar diretamente)
2. Se não existir, implementar WebView-based auth na app escola-pais
3. Como fallback, indicar que a funcionalidade requer app oficial SIGE instalada
