# Tuning report (walk-forward)

Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.

## M2
- pairs pooled: 22
- default: train [1676, 49.5], val [682, 51.3], test [748, 50.8]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept

## M5
- pairs pooled: 22
- default: train [1997, 52.0], val [765, 50.7], test [735, 50.6]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 95, 'pb_tol': 0.3, 'max_dist': 1.0, 'rsi_hard': False}
- chosen: train [258, 56.6], val [75, 56.0], **test [82, 63.4]**
- applied by the bot: yes

## M15
- pairs pooled: 22
- default: train [1865, 50.5], val [649, 45.8], test [735, 49.3]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept
