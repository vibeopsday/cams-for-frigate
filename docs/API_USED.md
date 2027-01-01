# Frigate API used (verified against the upstream OpenAPI spec, Frigate 0.18)

| Purpose | Endpoint |
|---|---|
| Login (JWT cookie) | `POST /api/login` `{user,password}` |
| Does an address answer (guided setup, home/away choice); the version is written to the problem log | `GET /api/version` |
| Go2rtc stream names | `GET /api/go2rtc/streams` (keys) — extra live stream choices |
| Camera list | `GET /api/config` → `cameras.*.enabled`, `cameras.*.live.streams` |
| Alerts | `GET /api/review?severity=alert&after=1&limit=&before=&cameras=a,b` (cameras optional, comma-separated; without `after` Frigate returns the last 24 hours, and it takes 0 as missing; `end_time` is null while the alert goes on; `has_been_reviewed` is per Frigate user; `reviewed=0` gives only the new ones) |
| Alerts per day, all and viewed | `GET /api/review/summary?timezone=&cameras=` → `<yyyy-MM-dd>.total_alert`, `.reviewed_alert` (per Frigate user) |
| Mark alerts as viewed (the only change the app makes on the server) | `POST /api/reviews/viewed` `{ids,reviewed:true}`; any logged-in role |
| Camera online state | `GET /api/stats` → `cameras.<name>.camera_fps` (field checked in the 0.18.0 source; the OpenAPI spec does not describe the body) |
| Frame while dragging the timeline | `GET /api/{camera}/recordings/{time}/snapshot.jpg?height=` |
| Event preview clip | `GET /api/review/{id}/preview?format=mp4` (short low-quality mp4 made by Frigate; streamed, never stored) |
| Event thumbnail | `GET /api/events/{id}/thumbnail.jpg` |
| Live snapshot | `GET /api/{camera}/latest.jpg?h=` |
| Recording days/hours | `GET /api/{camera}/recordings/summary?timezone=` |
| Recording segments (timeline), one hour at a time | `GET /api/{camera}/recordings?after=&before=` → `start_time,end_time,motion,objects` per segment |
| Recording / event playback | `GET /vod/{camera}/start/{ts}/end/{ts}/index.m3u8` (HLS) |
| Live stream | `WSS /live/mse/api/ws?src={camera}` — go2rtc MSE WebSocket via Frigate's nginx: the app sends `{"type":"mse","value":"<codecs>"}` and receives fragmented-MP4 chunks played by ExoPlayer. Frigate does **not** expose go2rtc's HTTP/HLS stream (it returns the web UI HTML) |
