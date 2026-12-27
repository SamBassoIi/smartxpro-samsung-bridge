# Smart X Pro Bridge (Samsung Camera)

App Android (Kotlin) para conectar via Bluetooth LE ao gimbal **SMART_Xpro** (AOCHUAN / Yunteng / WiWU) e controlar a **câmera original da Samsung** (foco manual no modo Pro/Vídeo Pro, zoom e botão gravar) com painel de controle persistente nas notificações.

## Protocolo BLE decodificado
- **Serviço:** `0xFFE0` (`0000ffe0-0000-1000-8000-00805f9b34fb`)
- **RX (Notify):** `0xFFE2`
- **TX (Write):** `0xFFE1`
- **Bateria:** `0x180F` / `0x2A19`
- **Frame (9 bytes, às vezes 2 concatenados em 18 bytes):**
  `[0x55, 0x0B, 0x04, CMD, 0x02, 0x02, CTRL, VAL_i8, CHECKSUM]`
  onde `CHECKSUM = sum(bytes[1..7]) & 0xFF`.
  - **Foco:** `CMD=0x86`, `CTRL=0x00`, `VAL=-3` (`0xFD`) / `+3` (`0x03`)
  - **Zoom:** `CMD=0x86`, `CTRL=0x01`, `VAL=-3` / `0` / `+3`
  - **Botão Gravar:** `CMD=0x84`, `CTRL=0x04`, `VAL=1`

## Como baixar e instalar no Galaxy A55 5G
1. Abra a aba **Releases** deste repositório no celular e baixe **`app-debug.apk`**.
2. Instale o APK (permitindo instalar apps desconhecidos pelo navegador).
3. Para ativar a **Acessibilidade** em APK instalado fora da Play Store na One UI:
   - Vá em **Configurações → Aplicativos → Smart X Pro Bridge → menu (⋮) → Permitir configurações restritas**.
   - Depois volte no app, toque em **Acessibilidade** e ative **Smart X Pro Bridge**.
4. Toque em **Conectar** e deixe o app rodar com o painel nas notificações enquanto usa o modo **Pro / Vídeo Pro** da câmera Samsung.
