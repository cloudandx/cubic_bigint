# Cubic BigInt

Fabric mod for Minecraft 26.4.1 that splits chunks into 16x16x16 cubes, backs horizontal and vertical world coordinates with arbitrary-precision integers, and adds a custom 3D lighting engine and world generator UI.

> **Important notice (Beta & Vanilla Noise):**
> - This mod changes chunk storage and coordinate handling — test on a new world, or back up existing worlds first.
> - Extending coordinates to BigInteger touches deep parts of world generation and may unintentionally alter or break vanilla terrain noise in edge cases. Our goal is to stay as faithful to vanilla Minecraft as possible under BigInteger coordinates. If you spot any noticeable noise distortion or major difference from vanilla terrain, please open an issue right away so it can be investigated and fixed.

## Features

- **16x16x16 cubic chunks:** Vertical sections above and below vanilla build limits are stored and streamed dynamically instead of being capped to a fixed column height.
- **BigInteger / BigDecimal coordinates:** Entity positions, chunk origins, and commands use arbitrary-precision coordinates with automatic origin rebasing so rendering and physics stay centered near zero at extreme distances.
- **Custom 3D lighting engine:** Per-cube sky and block light propagation designed for unbounded vertical height, with dark interiors and proper sky occlusion.
- **Custom Cubic WorldGen & preview screen:** Built-in `Custom Cubic` and `Flat Cubic` world presets with a live 3D / 2.5D / 2D preview screen, BigInt seed input, and configurable noise / ore / cave / biome parameters.
- **Natural-overflow Far Lands options:** Optional Far Lands toggle supporting Beta 1.7.3, Beta 1.8–1.13.2, and 1.18.2+ noise wrapping behavior, letting coordinates overflow naturally into Far Lands, Further Lands, and Fringe Lands, with separate toggles for breaking past Y=319, Sky Far Lands (+Y), and Void Far Lands (-Y).
- **Extended commands:** `/tp`, `/bigtp`, `/bigpos`, `/biglight`, `/cubicinfo`, `/cubicworldgen`, `/setblock`, `/fill`, and `/locate` accept BigInt coordinates and basic math expressions (such as `2^64`, `2**100`, `10x10^20`, `Integer.MAX_VALUE`, `Double.MAX_VALUE`).

## Requirements

- **Minecraft:** 26.4.1
- **Mod Loader:** Fabric Loader `>= 0.20.1`
- **Dependencies:** Fabric API
- **Java:** 25 or newer
- **Environment:** Required on both client and server

## Compatibility & Known Limitations

- **Tested with:** Sodium `0.9.4`, Lithium `0.27.1`, and Iris `1.12.5` (optional compatibility mixins are included).
- **Other core mods:** Mods that heavily rewrite chunk storage, lighting engines, or coordinate systems (such as Distant Horizons or C2ME) are not guaranteed to work together.
- **Multiplayer:** Dedicated server support with multiple players spread across extreme coordinates is still being tested.
- **WorldGen modes:** Full natural-overflow Fringe Lands behavior is currently verified on Classic Cubic and Hybrid generator modes; Modern NoiseRouter mode still scales extreme exponents down for stability.
- **Indev / Infdev noise eras:** Planned for a later update once exact noise ports are ready.

## License

Licensed under **GNU AGPL-3.0-or-later**. See [LICENSE](LICENSE) for details.

---

# Cubic BigInt（繁體中文）

適用於 Minecraft 26.4.1 的 Fabric 模組：將區塊改為 16×16×16 立方體，水平與垂直座標全面支援任意精度大整數（BigInteger / BigDecimal），並內建自製 3D 光照引擎與世界生成設定介面。

> **重要提醒（測試版與原版噪聲）：**
> - 本模組會改動區塊儲存格式與座標系統，建議優先用新世界測試，或務必先備份原有存檔。
> - 將座標擴展至 BigInteger 會牽動底層世界生成流程，部分情況下仍可能意外破壞或改變原版地形噪聲。本模組的初衷，是讓玩家盡可能原汁原味地體驗 BigInteger 座標下的 Minecraft；如果你發現任何明顯扭曲或大幅偏離原版噪聲的地方，請立即提交 Issue 回報，我們會優先排查修正。

## 主要功能

- **16×16×16 立方區塊：** 打破原版高度限制，上下區段皆可動態生成與載入。
- **任意精度座標（BigInteger / BigDecimal）：** 透過動態原點重定位（Origin Rebasing），在極遠座標下仍能維持正常的實體移動、碰撞與畫面渲染。
- **自製 3D 光照系統：** 針對無限高度設計的天空光與方塊光傳播，支援正確的暗處遮蔽。
- **Custom Cubic 世界生成與預覽介面：** 提供 `Custom Cubic` 與 `Flat Cubic` 世界預設，內建即時 3D / 2.5D / 2D 地形預覽、BigInt 種子碼輸入，以及噪聲、礦物、洞穴、群系等進階設定。
- **原生溢位邊境之地選項：** 可自由開關邊境之地並切換 Beta 1.7.3、Beta 1.8–1.13.2、1.18.2+ 的噪聲模式，依原版數學規則自然溢位生成邊境之地、遙遠之地與邊緣之地；並可獨立控制是否容許突破 Y=319、天空邊境之地（+Y）與虛空邊境之地（-Y）。
- **大數指令支援：** `/tp`、`/bigtp`、`/bigpos`、`/biglight`、`/cubicinfo`、`/cubicworldgen`、`/setblock`、`/fill`、`/locate` 皆支援 BigInt 座標與算式輸入（例如 `2^64`、`2**100`、`10x10^20`、`Integer.MAX_VALUE`、`Double.MAX_VALUE`）。

## 安裝需求

- **Minecraft：** 26.4.1
- **模組載入器：** Fabric Loader `>= 0.20.1`
- **必要前置：** Fabric API
- **Java：** 25 以上
- **安裝端：** 客戶端與伺服器端皆須安裝

## 相容性與已知限制

- **已測試相容：** Sodium `0.9.4`、Lithium `0.27.1`、Iris `1.12.5`（內建對應相容層）。
- **其他底層模組：** 若同時安裝會大幅改寫區塊儲存、光照引擎或座標系統的模組（如 Distant Horizons、C2ME 等），可能會發生衝突。
- **多人伺服器：** 多位玩家同時位於極端遠距座標的獨立伺服器（Dedicated Server）情境仍在持續測試中。
- **世界生成模式差異：** 完整原生溢位的邊緣之地目前在 Classic Cubic 與 Hybrid 模式下已實測驗證；Modern NoiseRouter 模式對超大指數仍保有穩定性縮放。
- **早期歷史噪聲（Indev / Infdev）：** 預計於後續版本補齊原版噪聲移植後開放。

## 授權條款

本專案採用 **GNU AGPL-3.0-or-later** 授權，詳見 [LICENSE](LICENSE)。
