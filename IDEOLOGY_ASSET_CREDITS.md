# Historical Nations Core — Ideology Asset Credits & Licensing

All ideological emblems bundled in Historical Nations Core were individually verified on [Wikimedia Commons](https://commons.wikimedia.org/), downloaded locally during development, rasterized into uniform 128×128 transparent RGBA PNG textures (`assets/historical_nations/textures/gui/ideology/historical/*.png` and `neutral/*.png`), and packaged locally in mod resources. No assets are downloaded dynamically during gameplay.

> **Historical Neutrality & Representative Symbolism Notice**
> Several political ideologies (including Liberalism, Conservatism, Nationalism, and Non-Aligned states) do not possess a single universally accepted emblem. Where no universal emblem exists, a historically documented, non-partisan representative symbol has been chosen and documented below. No specific real-world political party's copyrighted or trademarked logo is used as the emblem of an entire ideology.
>
> Historically sensitive emblems (such as the Roman/Italian-era *fasces*, the *hammer and sickle*, and the *red star*) are presented strictly in a neutral 1936–1950 historical context without glorification. Server administrators may switch all clients to the **Neutral Icon Pack** (`useNeutralIdeologyIcons = true` in `historical_nations-politics.toml` or via `/hnc admin ideology neutralicons true`) in jurisdictions or communities with restrictions on historical political iconography.

---

## 1. Historical Icon Pack (`textures/gui/ideology/historical/*.png`)

| Ideology | Local Texture | Wikimedia Commons File | Author(s) | License | Attribution Required | Commercial / Mod Rights | Jurisdictional & Context Notes |
|---|---|---|---|---|---|---|---|
| **Liberalism** | `historical/liberalism.png` | [File:Torch - Delapouite - game-icons.svg](https://commons.wikimedia.org/wiki/File:Torch_-_Delapouite_-_game-icons.svg) | Delapouite (game-icons.net) | **CC BY 3.0** ([deed](https://creativecommons.org/licenses/by/3.0/)) | Yes (credited here) | Commercial redistribution & modification permitted with attribution | Representative symbol (Torch of Liberty); Liberalism has no single universal emblem. |
| **Conservatism** | `historical/conservatism.png` | [File:Classical building Pinhead icon.svg](https://commons.wikimedia.org/wiki/File:Classical_building_Pinhead_icon.svg) | Maki contributors (Pinhead icon library) | **CC0 1.0** ([deed](https://creativecommons.org/publicdomain/zero/1.0/)) | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Representative institutional symbol (Classical Portico/Columns) symbolizing constitutional & institutional continuity; Conservatism has no universal emblem. |
| **Social Democracy** | `historical/social_democracy.png` | [File:Fist and rose.svg](https://commons.wikimedia.org/wiki/File:Fist_and_rose.svg) | PapaRappa97 | **CC0 1.0** ([deed](https://creativecommons.org/publicdomain/zero/1.0/)) | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Generic international social-democratic rose emblem (not tied to a single national party logo). |
| **Socialism** | `historical/socialism.png` | [File:Red star.svg](https://commons.wikimedia.org/wiki/File:Red_star.svg) | Zscout370 and F l a n k e r | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Classic five-pointed red star of socialist movements. Wikimedia notes `insignia\|communist` legal restrictions in certain jurisdictions (e.g., Hungary, Latvia, Lithuania, Poland, Ukraine); replaced by `Cogwheels.svg` in the Neutral Pack. |
| **Communism** | `historical/communism.png` | [File:Hammer and sickle red on transparent.svg](https://commons.wikimedia.org/wiki/File:Hammer_and_sickle_red_on_transparent.svg) | odder | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Classic hammer-and-sickle emblem (rendered in antique gold on deep crimson medallion). Wikimedia notes `communist` symbol restrictions in certain jurisdictions (e.g., Hungary, Latvia, Lithuania, Poland, Ukraine, Georgia, Indonesia); replaced by a neutral gold star in the Neutral Pack. |
| **Fascism** | `historical/fascism.png` | [File:Fasces lictoriae.svg](https://commons.wikimedia.org/wiki/File:Fasces_lictoriae.svg) | F l a n k e r | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Historically contextualized classical Roman *fasces* associated with 1922–1943 Italian Fascist state iconography. Intentionally avoids Nazi *Hakenkreuz* imagery restricted under German StGB §86a and Austrian Verbotsgesetz. Replaced by a neutral geometric shield in the Neutral Pack. |
| **Monarchism** | `historical/monarchism.png` | [File:Royal crown.svg](https://commons.wikimedia.org/wiki/File:Royal_crown.svg) | Koyos | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Generic heraldic royal crown representing constitutional and absolute monarchy. |
| **Nationalism** | `historical/nationalism.png` | [File:Laurel wreath.svg](https://commons.wikimedia.org/wiki/File:Laurel_wreath.svg) | Indolences | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Representative civic heritage symbol (Classical Laurel/Olive Wreath); Nationalism has no single universal emblem. |
| **Agrarianism** | `historical/agrarianism.png` | [File:Wheat garb.svg](https://commons.wikimedia.org/wiki/File:Wheat_garb.svg) | LadyofHats | **CC0 1.0** ([deed](https://creativecommons.org/publicdomain/zero/1.0/)) | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Classic heraldic golden wheat sheaf (*garb*) tied with a crimson band on an olive-green medallion, representing historical 1936–1950 agrarian, peasant, and rural economic movements without using any specific party trademark. |
| **Non-Aligned** | `historical/non_aligned.png` | [File:Peace dove.svg](https://commons.wikimedia.org/wiki/File:Peace_dove.svg) | Elembis, Sammy pompon, and Mark Miller | **Public domain** | No (credited voluntarily) | Unrestricted commercial redistribution & modification | Representative neutral diplomatic emblem (Dove with Olive Branch); Non-Aligned states have no universal emblem. |

---

## 2. Neutral Icon Pack (`textures/gui/ideology/neutral/*.png`)

Enabled via `useNeutralIdeologyIcons = true` for servers that prefer non-controversial civic iconography across all jurisdictions.

| Ideology | Local Texture | Wikimedia Commons File | Author(s) | License | Attribution Required | Commercial / Mod Rights | Notes |
|---|---|---|---|---|---|---|---|
| **Liberalism** | `neutral/liberalism.png` | [File:Scale of justice 2.svg](https://commons.wikimedia.org/wiki/File:Scale_of_justice_2.svg) | DTR | **Public domain** | No | Unrestricted | Neutral legal/constitutional scales emblem. |
| **Conservatism** | `neutral/conservatism.png` | [File:Classical building Pinhead icon.svg](https://commons.wikimedia.org/wiki/File:Classical_building_Pinhead_icon.svg) | Maki contributors | **CC0 1.0** | No | Unrestricted | Neutral classical portico emblem. |
| **Social Democracy** | `neutral/social_democracy.png` | [File:Heart Pinhead icon.svg](https://commons.wikimedia.org/wiki/File:Heart_Pinhead_icon.svg) | Quincy Morgan (Pinhead icon library) | **CC0 1.0** | No | Unrestricted | Neutral civic welfare emblem. |
| **Socialism** | `neutral/socialism.png` | [File:Cogwheels.svg](https://commons.wikimedia.org/wiki/File:Cogwheels.svg) | Public Domain (via rawpixel) | **CC0 1.0** | No | Unrestricted | Neutral cooperative industry cogwheels replacing the Red Star. |
| **Communism** | `neutral/communism.png` | [File:Black star.svg](https://commons.wikimedia.org/wiki/File:Black_star.svg) | Indolences | **Public domain** | No | Unrestricted | Neutral geometric gold five-pointed star replacing the Hammer and Sickle. |
| **Fascism** | `neutral/fascism.png` | [File:Shield Pinhead icon.svg](https://commons.wikimedia.org/wiki/File:Shield_Pinhead_icon.svg) | Quincy Morgan, Temaki contributors | **CC0 1.0** | No | Unrestricted | Neutral geometric authority shield replacing the Fasces. |
| **Monarchism** | `neutral/monarchism.png` | [File:Royal crown.svg](https://commons.wikimedia.org/wiki/File:Royal_crown.svg) | Koyos | **Public domain** | No | Unrestricted | Generic heraldic crown. |
| **Nationalism** | `neutral/nationalism.png` | [File:Oak leaf Pinhead icon.svg](https://commons.wikimedia.org/wiki/File:Oak_leaf_Pinhead_icon.svg) | GitHub user `@ooosssay` (Pinhead icon library) | **CC0 1.0** | No | Unrestricted | Neutral botanical heritage oak leaf. |
| **Agrarianism** | `neutral/agrarianism.png` | [File:Wheat - Lorc - game-icons.svg](https://commons.wikimedia.org/wiki/File:Wheat_-_Lorc_-_game-icons.svg) | Lorc (game-icons.net) | **CC BY 3.0** ([deed](https://creativecommons.org/licenses/by/3.0/)) | Yes (credited here) | Commercial redistribution & modification permitted with attribution | Neutral stylized wheat stalks icon tinted antique gold on an olive-green medallion. |
| **Non-Aligned** | `neutral/non_aligned.png` | [File:Globe icon.svg](https://commons.wikimedia.org/wiki/File:Globe_icon.svg) | Sarang | **Public domain** | No | Unrestricted | Neutral diplomatic globe emblem. |

---

## 3. Texture Processing & Attribution Compliance

- **Transformations performed:** Each verified Wikimedia Commons SVG was rasterized cleanly with alpha transparency, trimmed to exact bounds, fitted to uniform 64% medallion inner scale with 4× supersampled Lanczos anti-aliasing, set on a standardized dark enamel medallion with an antique-gold beveled rim, and exported as a 128×128 RGBA PNG (plus a 320×32 10-slot legacy strip atlas at `textures/gui/ideologies.png`).
- **CC BY 3.0 Attribution Notices:**
  - `historical/liberalism.png` incorporates the Torch vector icon created by **Delapouite** (originally published on game-icons.net and hosted on Wikimedia Commons as `File:Torch - Delapouite - game-icons.svg`), licensed under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), recolored to antique gold and framed on a dark steel-blue medallion.
  - `neutral/agrarianism.png` incorporates the Wheat vector icon created by **Lorc** (originally published on game-icons.net and hosted on Wikimedia Commons as `File:Wheat - Lorc - game-icons.svg`), licensed under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), recolored to antique gold and framed on an olive-green medallion.
- **Original unmodified SVGs** downloaded during development are archived outside the release JAR under `D:\historicalnationscore\build\ideology-assets\raw_svg\` for provenance auditing.
