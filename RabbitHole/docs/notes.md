# Notes

## Wikimedia's rules (read 2026-12-26)
- User agent: "name/version (contact)", and a web page is enough as contact. https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy
- With such an agent 200 questions a minute, at most 3 at once, gzip; after 429 or 503 wait for Retry-After, or 5 seconds.
  https://www.mediawiki.org/wiki/Wikimedia_APIs/Rate_limits
- Pictures only in the widths 20, 40, 60, 120, 250, 330, 500, 960, ... https://www.mediawiki.org/wiki/Common_thumbnail_sizes
- Text: CC BY-SA 4.0, and a link to the article names the authors. https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use

## Their answers
- action=parse with section=N has no contents of the whole page, so opening asks twice at once: prop=tocdata, and prop=text with section=0.
  prop=sections is deprecated. https://www.mediawiki.org/wiki/API:Parsing_wikitext
- Sections aren't kept ready by Wikipedia: usually 0.3 to 1.5 s, with big tables up to 10 s. A whole page is ready in 0.4 s but is ten times as big.
- A section is rendered like a preview, so it can have warnings meant for authors (preview-warning, mw-ext-cite-error).
- Formulas are MathML without TeX since 2026.
- /w/rest.php/v1/search/title gives suggestions with descriptions; /search/page looks in the texts. rest_v1 is being phased out.

## Android
- HttpsURLConnection goes around a proxy that refuses, so a dead proxy is no test for a lost connection.
