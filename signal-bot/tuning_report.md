# Tuning report (walk-forward)

Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.

## M2
- pairs pooled: 22
- default: train [1731, 46.7], val [610, 52.0], test [631, 51.2]  ([trades, win%])
- chosen (on train+val): {'min_adx': 26, 'min_score': 95, 'pb_tol': 0.2, 'max_dist': 1.0, 'rsi_hard': False}
- chosen: train [307, 52.1], val [100, 49.0], **test [111, 48.6]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M5
- pairs pooled: 22
- default: train [2077, 50.6], val [691, 52.4], test [717, 53.0]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 95, 'pb_tol': 0.2, 'max_dist': 1.5, 'rsi_hard': False}
- chosen: train [288, 52.1], val [115, 53.9], **test [132, 56.8]**
- applied by the bot: yes

## M15
- pairs pooled: 22
- default: train [1856, 49.7], val [719, 49.5], test [670, 45.4]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 95, 'pb_tol': 0.5, 'max_dist': 1.0, 'rsi_hard': False}
- chosen: train [297, 52.5], val [109, 45.9], **test [118, 50.8]**
- applied by the bot: no (did not beat the default on the untouched test block)
