# Changelog

## [0.2.0](https://github.com/tebben/kist/compare/v0.1.0...v0.2.0) (2026-12-18)


### Features

* **ask:** fold reply sources, timing and save into one footer line ([#51](https://github.com/tebben/kist/issues/51)) ([aab573f](https://github.com/tebben/kist/commit/aab573f179f1dd85e2e05cd50ee80578a49b7518))
* **engine:** open Local Engine as an index of rows with live values ([#55](https://github.com/tebben/kist/issues/55)) ([55636e2](https://github.com/tebben/kist/commit/55636e24bf43cbd35e80f8bd197078db5f459665))
* **header:** run the main display edge to edge ([#66](https://github.com/tebben/kist/issues/66)) ([42acf96](https://github.com/tebben/kist/commit/42acf968a011b854e49c963ed8f70b56e1526180))
* **icon:** replace the dot-matrix K with a keepsake chest line drawing ([#50](https://github.com/tebben/kist/issues/50)) ([62cc521](https://github.com/tebben/kist/commit/62cc52167f72a7410cf1a1269c051fc9f5fe052d))
* **inspector:** set the memory sheet apart from the app behind it ([#46](https://github.com/tebben/kist/issues/46)) ([889569d](https://github.com/tebben/kist/commit/889569d429bae979c79b2e149b6af7a30a445dba))
* **inspector:** show the memory heading as an LCD readout ([#65](https://github.com/tebben/kist/issues/65)) ([92babed](https://github.com/tebben/kist/commit/92babed7b13be0a41ccb9c7ed08928297f9f85ee))
* **inspector:** spec rows for space, type and details, pinned keys ([#53](https://github.com/tebben/kist/issues/53)) ([c583bee](https://github.com/tebben/kist/commit/c583beeae6b9d212c59d0dd4dc0871c3842429de))
* **map:** browse memories on a map and set known places on it ([#47](https://github.com/tebben/kist/issues/47)) ([a571a1e](https://github.com/tebben/kist/commit/a571a1e56b196b3593c3a0a3c6fdef81df240c79))
* **stream:** document corner, recipe holes and receipt total readout ([#54](https://github.com/tebben/kist/issues/54)) ([52f8201](https://github.com/tebben/kist/commit/52f82018516fd13d8b81cfa5ac9a9b3d479920f0))
* **ui:** redesign Kist as a unibody K-01 OP-1 instrument deck ([#68](https://github.com/tebben/kist/issues/68)) ([467dac1](https://github.com/tebben/kist/commit/467dac189d3288bd4e94ce3a3ec6f66dd1a3f46f))
* **ui:** restyle the strip and display header as a segment LCD ([#49](https://github.com/tebben/kist/issues/49)) ([0bb9eb1](https://github.com/tebben/kist/commit/0bb9eb1fad5917681c8b9f85977ee2724c83930e))
* **ui:** set slot numbers, totals and headings in Exo 2 Light ([#58](https://github.com/tebben/kist/issues/58)) ([c275f0b](https://github.com/tebben/kist/commit/c275f0b8c5b2ea56276e461da92a80804ca124e1))
* **ui:** use a slide switch for on/off settings ([#57](https://github.com/tebben/kist/issues/57)) ([520588d](https://github.com/tebben/kist/commit/520588d175976ba6cee131b6fe6273c26c4cdb2e))
* **vault:** filter keys and LIST/MAP switch in the dock ([#56](https://github.com/tebben/kist/issues/56)) ([247bbd5](https://github.com/tebben/kist/commit/247bbd565aa461eb6c265c5a7cfdd45a4dbdc327))
* **vault:** show hit score blocks and FTS/VEC words inside the slot ([#52](https://github.com/tebben/kist/issues/52)) ([c6162d4](https://github.com/tebben/kist/commit/c6162d46c581538cb57950ffc1431188ee3de842))


### Bug Fixes

* **ask:** answer when-questions with the date a ticket names ([#42](https://github.com/tebben/kist/issues/42)) ([1a86858](https://github.com/tebben/kist/commit/1a86858850a4323a3814a1eb8dcd46ed96fbf522))
* **data:** keep structured facts for receipts only ([#40](https://github.com/tebben/kist/issues/40)) ([de54a58](https://github.com/tebben/kist/commit/de54a58bbfaf88c84bf9184fc3c65e195d8b6c92))
* **data:** run EmbeddingGemma 2 on CPU to avoid LiteRT GPU crash ([#38](https://github.com/tebben/kist/issues/38)) ([8e7e686](https://github.com/tebben/kist/commit/8e7e6866dc7f9f446ac8786200d1ad7209eee616))
* **enrichment:** detect and name the language for Auto summaries ([#41](https://github.com/tebben/kist/issues/41)) ([cd9d694](https://github.com/tebben/kist/commit/cd9d694546ac7e4dac1308fd697c8dcb1b291df8))
* **enrichment:** drop an AI summary that only rewords the photo caption ([#63](https://github.com/tebben/kist/issues/63)) ([3b48bc7](https://github.com/tebben/kist/commit/3b48bc727a56b80078fbe9d5c7fb3866adf5cb95))
* **header:** keep the status bar apart from the display ([#67](https://github.com/tebben/kist/issues/67)) ([23e8e82](https://github.com/tebben/kist/commit/23e8e82f4284a36b6fe143704c315bc49ecfbbde))
* **ocr:** preserve unquoted Unicode space in PaddleOCR character dict ([#69](https://github.com/tebben/kist/issues/69)) ([1c4a6b0](https://github.com/tebben/kist/commit/1c4a6b0f9c2f825f8bbf9b0ad92ab08c5bfc864d))
* **places:** ask the photo picker to keep GPS of picked photos ([#44](https://github.com/tebben/kist/issues/44)) ([a674927](https://github.com/tebben/kist/commit/a674927d062fa8280e4c3a4eabc938c71bf8dc43))
* **stream:** scroll to a memory right after saving it ([#45](https://github.com/tebben/kist/issues/45)) ([e76b282](https://github.com/tebben/kist/commit/e76b282636641e6a1b49b30883dbf1a4b529c299))
* **ui:** cap photo card height, add WebP thumbs and tidy inspector ([#37](https://github.com/tebben/kist/issues/37)) ([80cadc2](https://github.com/tebben/kist/commit/80cadc294abed7f4162b67a3e45d05d4ccd17ba1))
* **ui:** fold soft keyboard on submit, scroll, and tab switch ([#35](https://github.com/tebben/kist/issues/35)) ([d689420](https://github.com/tebben/kist/commit/d68942048db28eb3f781dd15458e2f76354790da))
* **ui:** keep the display header clock ticking on the minute ([#64](https://github.com/tebben/kist/issues/64)) ([8f5d7c9](https://github.com/tebben/kist/commit/8f5d7c94ab6f668b5d8bbd29a038d05fc0596109))
* **ui:** set help sentences in sentence case instead of caps mono ([#48](https://github.com/tebben/kist/issues/48)) ([f3b8320](https://github.com/tebben/kist/commit/f3b8320f5a8959c434ab29c3edc494e4b6080a6d))


### Performance

* filter the Vault in SQL, index duplicates and places, scope typing ([#61](https://github.com/tebben/kist/issues/61)) ([10c4e00](https://github.com/tebben/kist/commit/10c4e00c6aaf597f2a1b7292292800c22bdec412))
* keep search vectors in memory and trim per-keystroke work ([#60](https://github.com/tebben/kist/issues/60)) ([f280b38](https://github.com/tebben/kist/commit/f280b38071c2eeb83e13d044dfde637b33c38383))
* real WAL, cached search vectors and lighter slot previews ([#59](https://github.com/tebben/kist/issues/59)) ([b75f097](https://github.com/tebben/kist/commit/b75f09785e95b019f440b33a40cd7c1f15bdfb94))
* **search:** quantize search vectors to flat int8 ([#70](https://github.com/tebben/kist/issues/70)) ([e5a38fd](https://github.com/tebben/kist/commit/e5a38fd17374996d8527ee30c9e98bfdbf48f304))
