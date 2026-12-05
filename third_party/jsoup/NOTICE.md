# jsoup 1.17.2

Source: https://jsoup.org/ / https://github.com/jhy/jsoup ; MIT license in LICENSE.txt.
Pinned source artifact and SHA256: manifest.json. Sources are vendored for offline Java8 builds. InkNest uses jsoup only for parsing HTML fetched by the restricted BrowserPlugin, not jsoup's HTTP client.

Compile annotation dependency: JSpecify 0.3.0 (Apache-2.0); see JSPECIFY-LICENSE.txt and jspecify-manifest.json. Local change: removed Java9 MODULE annotation target from NullMarked to allow Java8 compilation; no other JSpecify behavior change. Both licenses are included in built jar under licenses/jsoup/.
