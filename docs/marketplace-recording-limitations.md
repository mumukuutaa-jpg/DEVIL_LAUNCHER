# Marketplace and recording limitations

## Coins and cosmetics

Theme unlocks cost 20,000 Marketplace coins per non-default preset. The cursor
bundle costs 20,000 Marketplace coins and covers Cursor Studio and every bundled
cursor preset. A purchase updates the wallet mirrors and the entitlement in one
Firebase transaction under the user's node. A repeat attempt for an already-owned
item does not deduct again. The UI waits for a committed transaction before
reporting success; if interrupted, reopen Marketplace and check ownership before
trying again. These use the Firebase Marketplace wallet, not the separate local
CoinsManager balance.

This is a client-side implementation, not a secure economy: existing rules allow
unauthenticated writes to individual users. Purchases, ownership, balances and
identities are not protected from a modified client. Rules actually deployed to
the database may also differ from `database.rules.json`; rejected writes are
reported and do not unlock items.

Coin gifting is unavailable: the checked-in rules do not allow an atomic update
across two user nodes. Charging one wallet and then separately crediting another
could lose coins or duplicate a gift after an interruption. A trusted service with
atomic/idempotent transfers and receipts is required before enabling it.

Marketplace top-pin boosts are unavailable and no boost is charged. A complete
implementation needs an authoritative, durable boost receipt and expiry that
all clients can observe for sorting, with atomic debit and recovery after app
interruption. Existing restrictions on layout writes and client-controlled time
make an unverified debit unsafe. A trusted service and appropriate database rules
are recommended. No rules are changed or deployed by these changes.

## Recorder watermark

The in-game recorder is currently locked as **Coming Soon**. Capture and new
watermark-removal purchases are disabled; previously recorded files and existing
watermark-removal entitlements are retained. The notes below describe the
previous experimental implementation, not an available recording feature.

The MediaProjection virtual display currently writes directly to the
MediaRecorder input surface. The launcher logo is an Android ImageView in the
game window, not composited into encoded frames. Depending on renderer, view
ordering and device capture behavior, the logo can be obscured or omitted from
the saved video. The 30,000-coin removal entitlement only controls that overlay;
it does not guarantee the logo was present in recordings before purchase.
Reliable frame-level watermarking would require an intermediate rendering
pipeline (for example, a SurfaceTexture/EGL compositor feeding the encoder),
handling frame timing, orientation and lifecycle and testing across devices and
renderers. The current recorder is video-only and stops when the game activity
pauses. No claim of guaranteed watermarking or device verification is made.
