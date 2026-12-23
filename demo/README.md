# Demo Frigate server

A real Frigate server with five looping video clips instead of cameras. Use it to try the app without cameras, to
reproduce a bug, or to take the screenshots in the README. Everything stays on this machine.

Needs: Docker, ffmpeg, and the official Frigate image (`docker pull ghcr.io/blakeblackshear/frigate:stable`;
tested with 0.18.4). The CPU detector is slow but needs no hardware.

```sh
scripts/demo.sh up       # first run downloads the clips (~110 MB) and converts them
scripts/demo.sh down     # stop
scripts/demo.sh clean    # stop and delete clips, recordings and the generated password
```

In the app type `10.0.2.2` from the Android emulator, or this computer's address from a phone on the same
network (then set `DEMO_BIND` in `demo/demo.env`). Username `admin`; Frigate prints the password once in its log:
`docker logs cams-demo-frigate 2>&1 | grep -i password`. Alerts start a few minutes after the first start.

Not every camera produces alerts: the clips were not filmed for detection, and the `highway` and `harbour` ones
did not trigger any in our runs.

## Clips

All from Wikimedia Commons, free to use without conditions. Checked against `clips.sha256`.

| Camera | Source file | Author | License |
|---|---|---|---|
| avenue | `1 hour Wilhelmshoeher Allee.ogv` | Arne Groh | Public domain |
| square | `Berbera-cityscape-evening.ogv` | Brian Dell | CC0 |
| harbour | `Berbera-cityscape-morning.ogv` | Brian Dell | CC0 |
| highway | `E18-Lysaker (02).ogv` | Kjetil_r | Public domain |
| backyard | `Africanis Dogs Resting In Grass.ogv` | Umngeni | CC0 |
