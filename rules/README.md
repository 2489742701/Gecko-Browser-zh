# Site rules

`site-rules.json` is downloaded by the browser every 10 hours (and with **Settings → Update
site rules now**). A copy is built into each APK. Raise `version` with every change: the
browser keeps whichever copy has the higher number.

The rules only say what must not be downloaded, plus CSS. They cannot contain scripts.

| Field | Meaning |
|---|---|
| `format` | Always `1`. Files with another format are ignored. |
| `version` | Whole number, `YYYYMMDDNN`. |
| `hosts` | Third-party hosts (with subdomains) that never start loading, by lite level: `1` Lite, `2` More lite, `3` Extra lite. Higher levels include the lower ones. A site's own requests to itself are not affected. |
| `embeds` | `[pattern, name]`. In Extra lite these third-party frames become a "Tap to load" box. |
| `maxImageKB` | Extra lite skips larger images (0 = no limit). They can still be opened on their own. |
| `sites` | Rules for single sites, see below. |

One entry in `sites`:

```json
{
  "match": ["example.com"],
  "level": 2,
  "block": ["cdn.example.net/heavy/*.js"],
  "allow": ["disqus.com/"],
  "css": ".promo { display: none !important; }"
}
```

- `match`: domains (subdomains included).
- `level`: lowest lite level the entry works at; `0` = always, also with lite mode off.
- `block` / `allow`: `host/path` prefixes; `*` matches anything. `allow` wins over every block.
- `noScript`: `true` loads the site's pages without any scripts. Only for sites whose text and
  pictures are in the HTML; check them before adding.
- `css`: added to the site's pages.
- `flatIcons`: `true` draws icons made with `mask-image` as plain pictures. Much faster scrolling
  on Android 4.x when a page has hundreds of them. Only for sites whose icon files are dark grey.

When a site misses something, **Menu → Load this site fully** switches all of this off for it.
**Menu → Load without scripts** does the opposite for any single site.
