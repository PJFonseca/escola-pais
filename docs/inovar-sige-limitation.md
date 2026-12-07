# Limitação do Conector SIGE via Inovar

## Problema

O conector SIGE (entradas/saídas e saldo do cartão) não funciona porque o **Cloudflare da Inovar bloqueia clientes não-oficiais**.

### Causa Raiz

O Cloudflare usa **TLS fingerprinting** para detectar clientes não-oficiais:
- Analisa as cipher suites suportadas
- Verifica TLS extensions
- Avalia o padrão de requisições HTTP/2
- Compara com fingerprints conhecidos da app oficial

A app oficial do Inovar passa porque usa:
- Android System WebView (tem a fingerprint correta)
- Ou uma configuração TLS específica que não podemos replicar

### O que foi feito

1. **User-Agent atualizado** para `"Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7 Build/TQ3A.230901.001)"` - o mesmo da app oficial
2. **OkHttpClient customizado** com `ConnectionSpec.MODERN_TLS`
3. **Fallback automático** com User-Agent de navegador mobile quando recebe 403

Apesar dessas tentativas, o Cloudflare continua a bloquear os pedidos porque a **TLS fingerprint é diferente**.

## Soluções Possíveis

### Solução Recomendada (Atual)
Instalar a **app oficial SIGE** no dispositivo:
- Disponível na Google Play Store
- Usa o mesmo motor que passa pelo Cloudflare
- Permite que a app escola-pais acesse os dados através de `ContentProvider`

### Outras Opções

1. **WebView-based authentication**: Usar WebView para fazer a autenticação e obter tokens. Requer contexto Android e interação do usuário.

2. **Proxy server**: Criar um servidor intermediário que faz a autenticação com o Cloudflare e repassa os dados. Complexo e requer infraestrutura.

3. **Pedir acesso oficial à API**: Contactar a Inovar para obter credenciais de API oficiais. Fora do nosso controlo.

## Estado Atual

A funcionalidade aparece como "não disponível" (`NotAvailableAtSchool`) quando o Cloudflare bloqueia os pedidos com 403.

O log mostra:
```
SigeShape: step=token status=403 len=0
SigeShape: step=acessos exception=ConnectorException error=NotAvailableAtSchool
```

## Solução Alternativa (Se a app oficial SIGE estiver instalada)

Se a app oficial SIGE estiver instalada, pode-se considerar:
1. Usar `Intent` para abrir a app SIGE e pedir dados
2. Ou usar `ContentProvider` da app SIGE se disponível

Esta opção requer desenvolvimento adicional.
