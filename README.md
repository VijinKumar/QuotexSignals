# Quotex Signals

Telegram signal bot (GitHub Actions, every 5 min) + Android app that shows the live signals.
Every push builds the APK: Releases -> latest build -> QuotexSignals.apk

## Setup (once)
1. Create a **public** repo (public = free unlimited Actions minutes, and the app can read state.json). Upload all these files to `main`.
2. Settings -> Actions -> General -> Workflow permissions -> **Read and write permissions**.
3. Settings -> Secrets and variables -> Actions -> New secret: `OANDA_API_KEY` (new practice key), `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`.
   (Chat id: message your bot, open https://api.telegram.org/bot<TOKEN>/getUpdates, read "chat":{"id":...})
4. Actions -> **Build APK** (runs by itself on the first upload) -> install the APK from Releases.
5. **Backtest pairs** runs by itself on the first upload and every Sunday (or run it manually). Only pair/timeframe combos passing the train + out-of-sample test are used; until it finishes the bot sends nothing.
6. **Signal Bot** starts by itself every 5 minutes. Nothing else to run.

Details of the strategy and files: signal-bot/README.md. Never commit keys; they live only in Secrets.
