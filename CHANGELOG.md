# Changelog

## 1.14.0

- Recordings open faster with cameras that record all day: the app first asks only which hours have recordings, and
  reads what is in an hour when you go there, not the whole day before.
- Going back 10 seconds in a recording is faster: the last half minute watched is kept in memory.
- With the phone upright, the free space under a landscape camera works like the picture: swipe to change camera, pinch
  to zoom, double tap to skip 10 seconds in the recordings.
- Pinching zooms in on the point between your fingers.
- The problem log says how long a recording took to start.

## 1.13.0

- With the phone upright, a landscape camera has its picture at the top and the controls under it, always shown, both
  live and in the recordings.
- The timeline is taller, sits higher on the screen and is in the same place for every camera, so it is easier to drag.
- Going between live and the recordings changes only the picture. The header, the clock and the timeline stay in place,
  and the old picture stays until the new one starts.
- Fix: full screen stays on when you go from the live picture to the recordings and back.
- Swiping goes round: after the last camera comes the first one, and back, both live and in the recordings.
- One button beside the zoom changes the stream of a camera that has more than one, and the choice is kept after a look
  at the recordings. The resolution is next to "Live".
- "See all" opens the alerts at the top, with the newest ones of all cameras.

## 1.10.2

- Events shows all the alerts Frigate has, grouped by day (Today, Yesterday, the date); older ones load as you scroll.
- Calendar in Events: jump to a day. Days with events are marked, and days with new events in another colour.
- "New" on the alerts you have not opened yet, on the Live screen, in Events and on the opened alert. It is kept in
  Frigate for your user, so it is the same on your other devices and in Frigate's own interface.
- "Mark all as viewed" in Events, for all cameras or only the chosen ones.
- Problem log in Settings, to attach to a bug report. It stays on the phone unless you share or save it; addresses,
  user, passwords and camera names are taken out.
- Shorter name under the icon: "Cams".

## 1.9.5

- Fix: with an `http://` address and a login, the session could go to another device that has the same address when the
  phone changed networks while the app was open. The app now logs in again after a network change. `https` addresses
  were not affected.

## 1.9.4

- Fix: with an `http://` address and a login, the app could send the password to another device that has the same
  address at another network. It now checks first that Frigate answers there. `https` addresses were not affected.
- Fix: with an `http://` home address and a login, another device at that address no longer stops the switch to the
  away address.

## 1.9.3

- Much faster start. The login session is kept on the phone, encrypted like the password, so opening the app again
  needs no new login (https addresses only: over http nothing proves the server, so the session is not kept).
- When a login is needed, the requests sent at start share one instead of each doing its own.
- The check for the home address no longer sends the login session.
- Fix: a broken video header from the server could crash the app.

## 1.9.0

- Hints on the real screens: the first time, the app dims the screen around the element to use and shows the
  gesture with a moving hand (tap a camera, swipe between cameras, drag the timeline back, tap Live, swipe an
  alert). "Skip" / "Skip all"; Settings > "Show hints again". Replaces the three-card tour.
- Language inside the app: Phone language / English / Română, from the first screen or Settings.
- "Arrange your cameras" after setup: place the cameras in the two columns of the Live grid.
- Setup asks for one address; tick "Different address when away" only if you use another one outside home. The
  same address typed twice is fine. Settings shows which one is used and can add, change or remove the away
  address without setting up again.
- Fix: with a custom layout, a camera in the right column without a partner on the left showed on the left.

## 1.8.1 — first public release

- Guided setup: type only the IP or name; the app tries the usual Frigate addresses, explains failures in plain
  words and asks once before trusting a self-signed certificate (pinned by SHA-256 from then on).
- Optional away-from-home address, chosen automatically; the home check never logs in to an unproven server.
- Password never sent in clear text to an `http` address the app picked by itself; no `https` → `http` redirects.
- Tour of the three hidden gestures (Settings > How to use).
- English and Romanian, per-app language on Android 13+.
- Fixes: a crash when opening a camera, a crash on Settings > Change, memory use of the image cache, a live stream
  that could fall behind without limit.
