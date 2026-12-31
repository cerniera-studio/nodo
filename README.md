# Nodo

Reminders as knots on one thread, for the Galaxy Z Fold. Part of the Cerniera family, built on the
[Kit](https://github.com/cerniera-studio/kit) to the Bellezza Necessaria mandate.

The crease is now: what's done lies on one side, what's to come on the other. An overdue knot
gathers against the crease in rosso until it is done or moved.

- **Pull the loose end** to tie a knot, and type what to remember. A time in the words ("Friday 9",
  "in 20 min", "tomorrow at 3pm") moves the knot there.
- **Drag a knot** along the thread to move it, or across the crease to mark it done.
- **Stretch the thread** to spread today out or squeeze next week in.
- **A knot's weight is its hold.** Light speaks once. Firm comes back once, 15 minutes later, if you
  ignore it. Tight comes back after 15 minutes, then 30, then every hour, until you tie it off or
  move it; at night it waits for 07:00 unless it was tied for that night. Knots that came due while
  the phone was off arrive together when it's back on.
- **A knot can wait for a moment** instead of a time: "when I'm home", "next time I open Spotify", or
  "when I unfold" (Spiegato, 31 Dec 2026), which comes due when the phone is opened after 30 minutes or
  more folded. Next unfold is also among a knot's Later choices. The last two need Fold Taskbar, which
  tells Nodo; without one that can, the words stay as typed and the choice isn't offered.
- **Tap a knot** for Later, Weight, Repeat, Done and Untie. **Tap the name** for settings.

Every build on `main` publishes a release with `Nodo.apk`; other branches publish a pre-release.
The emulator job checks all four shapes of the phone, ties and drags knots, and waits for a real
reminder to arrive as a notification.

Signed with a fixed, encrypted key in `signing/` so new builds install over old ones. Its password
is the org secret `CERNIERA_SIGNING_PASSWORD`. Personal sideloading only: never use it for a store release.

Google Play's version is the `release` build: shrunk, signed with an upload key from the repo's
secrets (`RELEASE_*`), and without the emulator's hooks. `.github/play-gate.sh` reads Play's rules
from the built app. Nodo has no internet access.
