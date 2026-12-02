# Signal bot setup (GitHub Actions)

1. Repo -> Settings -> Secrets and variables -> Actions -> add 3 secrets:
   OANDA_API_KEY (NEW practice key), TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID
   (chat id: send any message to your bot, open https://api.telegram.org/bot<TOKEN>/getUpdates, read "chat":{"id":...})
2. Repo -> Settings -> Actions -> General -> Workflow permissions -> "Read and write permissions".
3. Actions tab -> "Backtest pairs" -> Run workflow. Wait ~3 min, read signal-bot/backtest_report.md.
   Only pair/timeframe combos that pass train AND out-of-sample tests go into qualified.json.
4. Actions tab -> "Signal Bot" -> Run workflow (it then self-schedules every 5 min).
