# Distributing a widget

1. **Build** the widget in Weblet (Projects → New). Use *Test fetch* if it has a data source and
   *Install to my library* to try it on your own home screen.
2. **Set identity**: a stable *Widget ID* (never change it between releases) and a *Version*.
3. **Export .weblet** from the editor menu. Fix anything the validator lists. Keep the `.wledit`
   (Export .wledit) — it is the only editable copy.
4. **Host** the `.weblet` on any HTTPS server that returns the raw file with HTTP 200 (redirects must also
   be HTTPS). GitHub Pages, GitHub release assets, S3/R2, or your own web server work. No special
   content type is needed. Private/LAN addresses are rejected by the app.
5. **Share** the URL. Users open Weblet → *Add* → *Import .weblet from URL*, review the preview (author,
   version, the exact host the widget contacts, SHA-256) and tap *Add to library*.
   - One-tap link: `weblet://import?url=https%3A%2F%2Fexample.com%2Fmy-widget.weblet`
     (works from web pages, messages and QR codes on a phone with Weblet installed).
6. **Update**: raise the version, export again, replace the file at the same URL. Users choose
   *Check for update* on the library item; widgets already on the home screen update in place.

## Data-driven widgets

Your JSON endpoint must be public HTTPS, return `application/json` ≤ 256 KB and be fast. Weblet refreshes
at most every `refreshMinutes` (minimum 15) and only when the device is online with battery not low. Choose
paths that exist in your response; missing values fall back to your defaults. Do not put secrets in the
URL — package contents are readable by every user.

## Checklist

- [ ] Widget ID stable, version bumped
- [ ] Defaults make sense offline (that is what users see first)
- [ ] Text readable at the smallest size you expect; widgets are clipped, not scrolled
- [ ] `.wledit` backed up

## Downloads and signing

Every push to `main` publishes `Weblet.apk` to the `latest` release, so users can install directly from
the website (`index.html`) without building anything. All builds are signed with the fixed key in
`app/weblet-debug.keystore` (password `android`) so a new build installs over the previous one. The key is
public by design, so treat Weblet.apk as "installed from a trusted URL" rather than store-grade signed. To
sign with a private key instead, set the `SIGNING_KEYSTORE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`
and `SIGNING_KEY_PASSWORD` environment variables in CI.
