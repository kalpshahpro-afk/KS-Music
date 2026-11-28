# KS Music — Third-Party Licenses & Experimental Notice

## Experimental YouTube Music Integration (Opt-In)
KS Music includes an optional, **disabled-by-default** experimental YouTube Music search, streaming, and offline audio download integration intended strictly for **personal sideloaded use**.

- This integration is unofficial and is not affiliated with or endorsed by YouTube or Google.
- Stream extraction relies on parsing public web endpoints and may stop working whenever YouTube changes its APIs or page structure.
- When disabled in **Settings → YouTube Music (experimental)**, KS Music makes zero YouTube network requests and remains 100% offline-functional.

## NewPipeExtractor (GPLv3)
KS Music uses **NewPipeExtractor** (`com.github.teamnewpipe:NewPipeExtractor:v0.25.0`), maintained by TeamNewPipe:

- Repository: https://github.com/TeamNewPipe/NewPipeExtractor
- License: **GNU General Public License v3.0 (GPLv3)** (https://www.gnu.org/licenses/gpl-3.0.en.html)

Because NewPipeExtractor is licensed under **GPLv3**, distributing builds of KS Music that include NewPipeExtractor requires compliance with the terms of the GNU GPLv3 license (including providing corresponding source code and license text).
