# Legacy NewEra web ads

Current NewEra builds use Start.io rewarded videos through the Drive Reserve card. The video is requested from the phone after the user confirms they are parked and allows reward videos. The car must be disconnected. The current build disables the legacy web slots below, so changing `ads/config.json` has no effect on Drive Reserve.

Public release builds enable commercial videos with `-Pnewera.reserve.productionAds=true`. Debug builds and regular CI artifacts use Start.io test ads by default.

The app reads `ads/config.json` from the `main` branch at most every 12 hours. Changing this file changes the ads in every installed copy without a new release. Set `"enabled": false` to switch all ads off.

Ads appear on the **phone only**. They never appear on the head unit, during a CarLife session or while connecting, during initial setup, or in the first `quietDays` after install.

| Slot | Where | When |
| --- | --- | --- |
| `hero` | Card at the end of the home page, after the quick actions | From day `quietDays`. A live sponsor takes it first, otherwise the web tag |
| `bottom` | Slim banner under the connection card, below Connect | From day `fullDays` |
| `fullscreen` | Full screen, when the user turns on "Connect automatically": watching it for 5 s unlocks the setting for 7 days. Close works at once and leaves it off; if nothing loads, the setting turns on anyway | Each time it is turned on after the 7 days ran out. Closes itself if the tag does not fill within 6 s |

A web slot takes no space until its ad has actually loaded, so an empty network never leaves a gap. Ad links open in the user's browser, and only after a real tap.

## Example

```json
{
  "enabled": true,
  "quietDays": 7,
  "fullDays": 14,
  "fullscreenEveryHours": 24,
  "webBaseUrl": "https://hp8crn9vmd-code.github.io/NewEra/",
  "sponsors": [
    {
      "id": "cable-shop-2027-01",
      "from": "2027-01-01",
      "to": "2027-01-31",
      "title": { "en": "USB cables tested with NewEra", "ar": "كابلات USB مجرّبة مع NewEra" },
      "text": { "en": "Stable CarLife connection.", "ar": "اتصال CarLife ثابت." },
      "cta": { "en": "Learn more", "ar": "اعرف أكثر" },
      "url": "https://example.com/?ref=newera"
    }
  ],
  "web": {
    "hero": { "id": "adsterra-native-1", "height": 100, "html": "<script ...>paste the ad network code here</script>" },
    "bottom": { "id": "adsterra-banner-1", "height": 50, "html": "<script ...></script>" },
    "fullscreen": { "id": "adsterra-full-1", "html": "<script ...></script>" }
  }
}
```

- `id`: change it whenever the ad changes, so the app loads the new one.
- `height`: the web slot's height in dp, 50 to 320.
- `webBaseUrl`: the site address registered with the ad network. The ad code runs as if it were on that page.
- Sponsor `from` and `to` are inclusive dates. Sponsor links must start with `https://`.
