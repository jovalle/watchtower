# Changelog

All notable changes to Watchtower are documented here. Versions follow [Semantic Versioning](https://semver.org) and notes are generated from [Conventional Commits](https://www.conventionalcommits.org).

## [2.6.3](https://github.com/jovalle/watchtower/compare/v2.6.2...v2.6.3) (2026-12-08)

### 🐛 Bug Fixes

- **ui:** Use sentence case for questions and statuses ([`03f5ccf`](https://github.com/jovalle/watchtower/commit/03f5ccf29411e419557d632e0fd00f26c20e6c4a))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.6.3
```

**Full Changelog**: [`v2.6.2...v2.6.3`](https://github.com/jovalle/watchtower/compare/v2.6.2...v2.6.3)

<sub>1 commit · 2 days since v2.6.2</sub>

## [2.6.2](https://github.com/jovalle/watchtower/compare/v2.6.1...v2.6.2) (2026-12-06)

### 🐛 Bug Fixes

- **web:** Group hero carousel controls ([`c0079bc`](https://github.com/jovalle/watchtower/commit/c0079bc66b5c2eb6974274dc0f4871d0386caec5))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.6.2
```

**Full Changelog**: [`v2.6.1...v2.6.2`](https://github.com/jovalle/watchtower/compare/v2.6.1...v2.6.2)

<sub>1 commit · 1 day since v2.6.1</sub>

## [2.6.1](https://github.com/jovalle/watchtower/compare/v2.6.0...v2.6.1) (2026-12-05)

### 🐛 Bug Fixes

- **android:** Restore D-pad focus in TV settings ([`87b3010`](https://github.com/jovalle/watchtower/commit/87b3010ec183bf4ea201379210ed3e695ce469a5)) in [#73](https://github.com/jovalle/watchtower/pull/73)

  Give Settings predictable pane navigation, restore focus after dismissing overlays, and keep About actions reachable from the D-pad.

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.6.1
```

**Full Changelog**: [`v2.6.0...v2.6.1`](https://github.com/jovalle/watchtower/compare/v2.6.0...v2.6.1)

<sub>1 commit</sub>

## [2.6.0](https://github.com/jovalle/watchtower/compare/v2.5.1...v2.6.0) (2026-12-05)

### 🚀 Features

- **android:** Add GitHub release updater ([`744e4fa`](https://github.com/jovalle/watchtower/commit/744e4fa7bc05fcaf3d980f6306ddd84f737a0284)) in [#72](https://github.com/jovalle/watchtower/pull/72)

  Check stable GitHub releases from Settings and install signed APK updates through the Android package installer.

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.6.0
```

**Full Changelog**: [`v2.5.1...v2.6.0`](https://github.com/jovalle/watchtower/compare/v2.5.1...v2.6.0)

<sub>1 commit · 1 day since v2.5.1</sub>

## [2.5.1](https://github.com/jovalle/watchtower/compare/v2.5.0...v2.5.1) (2026-12-04)

### 🐛 Bug Fixes

- **deps:** Update dependency org.bouncycastle:bcpkix-jdk15to18 to v1.87 ([`805a79f`](https://github.com/jovalle/watchtower/commit/805a79f39b22d1f8272a214bc2145408ad09000a)) by @renovate[bot]
- **deps:** Update dependency org.conscrypt:conscrypt-android to v2.10.0 ([`cf3fc3c`](https://github.com/jovalle/watchtower/commit/cf3fc3cbf1a14794a2a309861072358f639b7417)) by @renovate[bot]

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.5.1
```

**Full Changelog**: [`v2.5.0...v2.5.1`](https://github.com/jovalle/watchtower/compare/v2.5.0...v2.5.1)

<sub>2 commits</sub>

## [2.5.0](https://github.com/jovalle/watchtower/compare/v2.4.0...v2.5.0) (2026-12-04)

### 🚀 Features

- **boxoffice:** Add native automatic request rules ([`4925558`](https://github.com/jovalle/watchtower/commit/492555896d58db95f42312fcc4d56a12dce3788b))
- **operations:** Track private viewing time and rehearse monitoring ([`2f346fa`](https://github.com/jovalle/watchtower/commit/2f346facfa4c7ce5217da6580ef58bd1ecf34957))
- **requests:** Acquire verified media over HTTPS ([`7984b57`](https://github.com/jovalle/watchtower/commit/7984b5711fe62594f4ae23c18f3bd285617dfee1))
- **requests:** Monitor newly announced series seasons ([`c30b7e4`](https://github.com/jovalle/watchtower/commit/c30b7e4b05d7ca6f9936683bde03972c67bfacf8))
- **requests:** Upgrade managed media with verified rollback ([`de9eb1b`](https://github.com/jovalle/watchtower/commit/de9eb1bec9a9d8e4f7a0d5394c8002d59f33cd59))
- **web:** Show verified Popcornmeter ratings ([`2ca3eb8`](https://github.com/jovalle/watchtower/commit/2ca3eb81ec623bd2ff5e95df0d310f849996b1b5))

### 🐛 Bug Fixes

- **player:** Offer playback on iOS after loading media metadata ([`0308f52`](https://github.com/jovalle/watchtower/commit/0308f5267f3a07358cdea20f321e31540aaa854c))
- **web:** Verify fresh container startup and TV smoke flows ([`ea97245`](https://github.com/jovalle/watchtower/commit/ea972456647c3fe8cb3949a1b6c1e26f20e230ca))
- Complete Android pairing and fulfillment acceptance checks ([`4d32568`](https://github.com/jovalle/watchtower/commit/4d3256837b04987309e66dea38e309fa2f475ef1))

<details>
<summary><strong>🔧 Maintenance</strong> (6)</summary>

- **release:** Recover signed Android release assets ([`47ed6e4`](https://github.com/jovalle/watchtower/commit/47ed6e4fdbf2b931a07c6195830f63458f210d6e))
- **release:** Recover Android assets after main CI ([`fba19e1`](https://github.com/jovalle/watchtower/commit/fba19e1a8e2293a0303b62f64a840ecc97f1f555))
- **release:** Publish Android assets for v2.4.0 ([`9c176da`](https://github.com/jovalle/watchtower/commit/9c176da2025e896e1ef45e4e28bb80555b573905)) in [#70](https://github.com/jovalle/watchtower/pull/70)
- **android:** Match playback countdown and scrub readouts ([`d56df1e`](https://github.com/jovalle/watchtower/commit/d56df1e3563c3c98d4426a1b03e595e413f20adc))
- **android:** Verify controls after navigation and focus changes ([`b0e6d18`](https://github.com/jovalle/watchtower/commit/b0e6d1897ae5440c86c3313c39d019a309ab4048))
- **android:** Keep touch navigation actions in view ([`8fc8027`](https://github.com/jovalle/watchtower/commit/8fc8027c9af361153f370c4df6fa00cdf0b42622))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.5.0
```

**Full Changelog**: [`v2.4.0...v2.5.0`](https://github.com/jovalle/watchtower/compare/v2.4.0...v2.5.0)

<sub>15 commits</sub>

## [2.4.0](https://github.com/jovalle/watchtower/compare/v2.3.2...v2.4.0) (2026-12-04)

### 🚀 Features

- **android:** Add configurable TV remote shortcuts ([`dec63ec`](https://github.com/jovalle/watchtower/commit/dec63ec16a10f32b873c14b712851f8b40316043))
- **discover:** Add weekend box office and quick requests ([`bc7a4c8`](https://github.com/jovalle/watchtower/commit/bc7a4c86d845174dff20caff8fc9516e905a6c90))
- **discover:** Link configured box office charts ([`a83e4b2`](https://github.com/jovalle/watchtower/commit/a83e4b248780fb1e01c933a8169078f77594d7dd))
- **discovery:** Add regional streaming offers ([`0d3b7e9`](https://github.com/jovalle/watchtower/commit/0d3b7e9d9a65f630de7a7f960dedf02ca4f3785d))
- **discovery:** Add the regional releases explorer ([`094ea1f`](https://github.com/jovalle/watchtower/commit/094ea1f98b84a3e96531130bba6a569adad23b46))
- **lan:** Publish Watchtower access and phone discovery ([`ac94824`](https://github.com/jovalle/watchtower/commit/ac9482462a36deab1a77611d8cfcc926b1952291))
- **operations:** Surface owner server activity ([`d170d42`](https://github.com/jovalle/watchtower/commit/d170d421ad32292af8a356fc60b1a065784915c2))
- **operations:** Add owner alerts and history export ([`fc18442`](https://github.com/jovalle/watchtower/commit/fc1844272538e6ab921f433c85f41e052e009596))
- **player:** Center web playback transport ([`aa2bc43`](https://github.com/jovalle/watchtower/commit/aa2bc43bcd4dff2fc7835fe875970ea433d10604))
- **player:** Add audio and subtitle picker ([`cd34081`](https://github.com/jovalle/watchtower/commit/cd3408107de3747e0187102962a1b0448a184b32))
- **player:** Add mobile seek and credits controls ([`43458d7`](https://github.com/jovalle/watchtower/commit/43458d7f375ba2cb792d83d8dbbeb46db2ca7bfb))
- **player:** Serve scoped scrub previews ([`8fd397f`](https://github.com/jovalle/watchtower/commit/8fd397f69e661f879a54e1a36ddd838e807fc4d6))
- **requests:** Add native request queue ([`c72fe7e`](https://github.com/jovalle/watchtower/commit/c72fe7e21ea130136efebafccd0276468f98500f))
- **requests:** Preview versioned quality profiles ([`aca4374`](https://github.com/jovalle/watchtower/commit/aca437482ed671f1190d72228e83638f81c2c5a8))
- **requests:** Import approved files into Plex libraries ([`73be2ce`](https://github.com/jovalle/watchtower/commit/73be2ceeaa16c210000fa1b15fdcbb79c771857a))
- **requests:** Run independent fulfillment worker ([`a82b907`](https://github.com/jovalle/watchtower/commit/a82b90742a43ae2f937eb64ce46d6be9bf4ecff3))
- **web:** Add slash shortcut for search ([`9658f35`](https://github.com/jovalle/watchtower/commit/9658f353935f817764debbb52bc3e53b88badffa))
- **web:** Add shared primary navigation ([`3d89415`](https://github.com/jovalle/watchtower/commit/3d89415fd6d2bd0e8b9eb233bc06197f4f101f43))
- **web:** Add mood-based shuffle ([`2f39c94`](https://github.com/jovalle/watchtower/commit/2f39c94911e973935a611dd01a0d862f9d6e3be8))
- **web:** Refine the featured carousel ([`1345f22`](https://github.com/jovalle/watchtower/commit/1345f2248e42429d92b1abf29baaae9f0c12a3f7))
- **web:** Add franchise timeline data ([`825cdee`](https://github.com/jovalle/watchtower/commit/825cdee5e96c514544b067b2b66919cd328fa988))
- **web:** Show franchise rails and timelines ([`04e1796`](https://github.com/jovalle/watchtower/commit/04e1796bde59e09f9d4503a90bb75f2dedd61b67))
- **web:** Rank weekly trending movies ([`c7ee09b`](https://github.com/jovalle/watchtower/commit/c7ee09b10ae6685c882d52c336ffdbd1ba3d55c7))
- **web:** Show verified source rating badges ([`4e73eef`](https://github.com/jovalle/watchtower/commit/4e73eefd2fc61e5a8596637291e95c5c85169024))
- **web:** Add private viewing stats ([`ee27569`](https://github.com/jovalle/watchtower/commit/ee275696538b8e3a5cd1266dc37fa52ce218759e))
- **web:** Show actor and director filmographies ([`9a59d96`](https://github.com/jovalle/watchtower/commit/9a59d960cb79104939fd9641bb549cf5309f3ff1))
- Collect and retain Plex playback activity ([`b06a8b5`](https://github.com/jovalle/watchtower/commit/b06a8b59a4ab08b259f6679090a4da68aeb9878e))

### 🐛 Bug Fixes

- **deps:** Update dependency androidx.compose:compose-bom to v2026.12.00 ([`20fb56c`](https://github.com/jovalle/watchtower/commit/20fb56c262fad085755d7f67521ecc4072b16e5c)) by @renovate[bot]
- **player:** Keep skip intro clear of the scrubber ([`86fd6ef`](https://github.com/jovalle/watchtower/commit/86fd6ef4d13b7303017905c7bdcb89ccabec03e8))
- **web:** Honor carousel motion preference ([`468f0b8`](https://github.com/jovalle/watchtower/commit/468f0b85d17b870e8bca7c0ad5dfa9c28212e452))

<details>
<summary><strong>🔧 Maintenance</strong> (2)</summary>

- **deps:** Update kotlin to v2.5.0 ([`0498856`](https://github.com/jovalle/watchtower/commit/04988568b757ad3dc4759fc7c1fc0e5591f7cd6c)) by @renovate[bot]
- **deps:** Update react hooks linting to v6 ([`83e28ee`](https://github.com/jovalle/watchtower/commit/83e28eeff5265dc3f0b80ac4bf3847a07fab397e))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.4.0
```

**Full Changelog**: [`v2.3.2...v2.4.0`](https://github.com/jovalle/watchtower/compare/v2.3.2...v2.4.0)

<sub>32 commits</sub>

## [2.3.2](https://github.com/jovalle/watchtower/compare/v2.3.1...v2.3.2) (2026-12-04)

### 🐛 Bug Fixes

- **deps:** Update dependency androidx.compose:compose-bom to v2026.12.00 ([`f103fb7`](https://github.com/jovalle/watchtower/commit/f103fb7ca5e0472aea67b479b5cc5ac327b01b15)) by @renovate[bot]
- **web:** Use the legacy React Hooks lint preset ([`6c07477`](https://github.com/jovalle/watchtower/commit/6c07477f975dd60094215871654bcb3c993f6028))

<details>
<summary><strong>🔧 Maintenance</strong> (2)</summary>

- **deps:** Update dependency eslint-plugin-react-hooks to v6 ([`faa267c`](https://github.com/jovalle/watchtower/commit/faa267c8fd7adb9e0b2e351f96ab83f942250d31)) by @renovate[bot]
- **deps:** Update kotlin to v2.5.0 ([`a46f76f`](https://github.com/jovalle/watchtower/commit/a46f76f8a28c7c3211cd5242104a967efd917844)) by @renovate[bot]

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.3.2
```

**Full Changelog**: [`v2.3.1...v2.3.2`](https://github.com/jovalle/watchtower/compare/v2.3.1...v2.3.2)

<sub>4 commits</sub>

## [2.3.1](https://github.com/jovalle/watchtower/compare/v2.3.0...v2.3.1) (2026-12-04)

### 🐛 Bug Fixes

- **android:** Keep remote focus inside floating sheets ([`3dbc53c`](https://github.com/jovalle/watchtower/commit/3dbc53cc0d422ee0f238b606fb9e32ef5d675fb7))
- **web:** Show a dedicated device link confirmation ([`39cf073`](https://github.com/jovalle/watchtower/commit/39cf07330197d4a9ec13bafeb341617732b43b9d))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.3.1
```

**Full Changelog**: [`v2.3.0...v2.3.1`](https://github.com/jovalle/watchtower/compare/v2.3.0...v2.3.1)

<sub>2 commits · 3 days since v2.3.0</sub>

## [2.3.0](https://github.com/jovalle/watchtower/compare/v2.2.0...v2.3.0) (2026-12-01)

### 🚀 Features

- Resize and transcode proxied artwork to webp via plex ([`a8d18dc`](https://github.com/jovalle/watchtower/commit/a8d18dcc0ad268fce8862bef7d24f5d4d8a73be6))
- Persist image cache in data volume with lru cap and deduplication ([`68839a7`](https://github.com/jovalle/watchtower/commit/68839a78ae8ec6528f757b73146e275bcfea0b4f))
- Cache discover and tmdb artwork locally and prefer plex clearlogos ([`c3497db`](https://github.com/jovalle/watchtower/commit/c3497db6d6c0d3f392ce727e34a5dbc3de8f74f8))
- Add throttled background library artwork warmer ([`b426507`](https://github.com/jovalle/watchtower/commit/b42650715711e2e1c9a8012972379ffd5049fd21))
- Add artwork cache stats, warmer controls, and larger android disk cache ([`1e14e08`](https://github.com/jovalle/watchtower/commit/1e14e08aad9e4a54ff77b8a78d0098bb37a2b81e))

### 🐛 Bug Fixes

- **deps:** Update dependency dotenv to v18 ([`2ee6144`](https://github.com/jovalle/watchtower/commit/2ee61446beb55f03db53808234032feb7b1c796c)) by @renovate[bot]
- **deps:** Update dependency lucide-react to v1 ([`282fb5a`](https://github.com/jovalle/watchtower/commit/282fb5a5812ee40acfaeee25ce6c5c8f1573f4d6)) by @renovate[bot]
- Harden image proxy dot-segment traversal and token param checks ([`673041a`](https://github.com/jovalle/watchtower/commit/673041a9ae34d3ce7c155486d6c5270b1a95fe3d))
- Normalize coalesced image fetch errors and test immutability classification ([`0d315f7`](https://github.com/jovalle/watchtower/commit/0d315f70ea44d51f86728c0e4fb6767c3545e8ce))
- Block artwork cache clear while warmer is running ([`e291f23`](https://github.com/jovalle/watchtower/commit/e291f23c2fb272ebb1a4092a935cd3bb714f49aa))
- Harden image proxy params, timeout, warmer polling, and test timing ([`33d7b1e`](https://github.com/jovalle/watchtower/commit/33d7b1eb711aa30ed75e6bfa70b6964a910fa5a5))

### 📚 Documentation

- **plan:** Add artwork caching and library warmer plan ([`a3944e5`](https://github.com/jovalle/watchtower/commit/a3944e53d98a64aa738ca04857150d894e4a63bc))

<details>
<summary><strong>🔧 Maintenance</strong> (1)</summary>

- **renovate:** Cap react to Remix 2 supported v18 range and hooks plugin to v5-v6 ([`ffdd627`](https://github.com/jovalle/watchtower/commit/ffdd627ee05a0314acb8c68fda93979ccd0918fb))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.3.0
```

**Full Changelog**: [`v2.2.0...v2.3.0`](https://github.com/jovalle/watchtower/compare/v2.2.0...v2.3.0)

<sub>13 commits</sub>

## [2.2.0](https://github.com/jovalle/watchtower/compare/v2.1.2...v2.2.0) (2026-12-01)

### 🚀 Features

- **android:** Overhaul mobile touch UI, collapsing details bar, and gesture cinema player ([`f049eb4`](https://github.com/jovalle/watchtower/commit/f049eb4cc6beac2d3d6f86965840baaf2a77f14c))
- **android-tv:** Eliminate backdrop seam, fix focus traps, and elevate 10-foot Luma UI ([`2ce67eb`](https://github.com/jovalle/watchtower/commit/2ce67eb83abe035ea3939093317aa9d015ca1e54))
- **web:** Polish streaming UI, inline episodes, player ergonomics, and device link flow ([`d208bdb`](https://github.com/jovalle/watchtower/commit/d208bdbbfe33d5edd0390530f5f4f5f2be995762))

### 🐛 Bug Fixes

- **android:** Repair inbox vector icon, enable edge-to-edge, and add shared media icons ([`09d8f81`](https://github.com/jovalle/watchtower/commit/09d8f8129f226b60ec01b365129e1410978b0633))
- **android:** Polish touch playback, search, and ratings ([`2a3e120`](https://github.com/jovalle/watchtower/commit/2a3e120f749858f1a17d56d18e6af98165041bf1))
- **android:** Resolve list state crash, polish touch icons and status pills, and align mobile tests ([`45de9ce`](https://github.com/jovalle/watchtower/commit/45de9ced63e2de9fc2d65eba18e7667713944238))
- **android:** Standardize card, cast, and hero dimensions across mobile and TV ([`ecaf29a`](https://github.com/jovalle/watchtower/commit/ecaf29aef7d713282ce94c5d831618c2eb047c25))
- **android:** Import BuildConfig in PairingScreen and migrate PlaybackScrubber to SliderState ([`a87062d`](https://github.com/jovalle/watchtower/commit/a87062d8e00f17bf4c284fde191d1025d989ffb5))
- **web:** Lock hero, poster, cast, episode, and recommendation heights against layout shift ([`292dc1a`](https://github.com/jovalle/watchtower/commit/292dc1ab6ba4a3d3be8910bbd216f95d2d160a15))

### 📚 Documentation

- **android:** Add APK distribution research and Downloader plan ([`c99c81c`](https://github.com/jovalle/watchtower/commit/c99c81c4a50dded25f8656951f679345596466fe))

<details>
<summary><strong>🔧 Maintenance</strong> (13)</summary>

- **deps:** Update docker/login-action action to v4 ([`0331fbe`](https://github.com/jovalle/watchtower/commit/0331fbed0c6ce391aa6cd52354787ac4f108f057)) by @renovate[bot]
- **deps:** Update dependency vite to v8 ([`314062c`](https://github.com/jovalle/watchtower/commit/314062c60ee1697616409ed539dbcf009e18271e)) by @renovate[bot]
- **deps:** Use the supported Vite 6.4.6 patch ([`23cfb57`](https://github.com/jovalle/watchtower/commit/23cfb57158f00e86c6af39e068d8395e42099b3c))
- **deps:** Update docker/build-push-action action to v7 ([`00a9d50`](https://github.com/jovalle/watchtower/commit/00a9d5028f552a0054379355679b2f85231474de)) by @renovate[bot]
- **ci:** Pin Docker Build Push Action v7.4.0 ([`1ab59b5`](https://github.com/jovalle/watchtower/commit/1ab59b5adce72908f20924844eec32ad0e7567ae))
- **ci:** Pin Docker login-action v4.8.0 ([`b4d368f`](https://github.com/jovalle/watchtower/commit/b4d368f4c38e873a46661faab3c170c4a11f2e30))
- **deps:** Update docker/setup-buildx-action action to v4 ([`b6998af`](https://github.com/jovalle/watchtower/commit/b6998aff4b12346b1836cbee64398aca07e3837c)) by @renovate[bot]
- **ci:** Pin Docker setup-buildx-action v4.4.1 ([`a83957c`](https://github.com/jovalle/watchtower/commit/a83957c669d1b3d8cf256848246ff7beeb67f07f))
- **git:** Add pre-push hook to block disallowed attribution ([`d7611cb`](https://github.com/jovalle/watchtower/commit/d7611cb887ef244fb6ae7758b1548f9610cf0707))
- **renovate:** Cap vite updates to Remix 2 supported v6 range ([`6b9aced`](https://github.com/jovalle/watchtower/commit/6b9aced74501801ffcc054628021825992d05cf4))
- **deps:** Update docker/setup-qemu-action action to v4 ([`b53cc71`](https://github.com/jovalle/watchtower/commit/b53cc71ba49664b96e820e253c1b2accb5358afc)) by @renovate[bot]
- **ci:** Pin Docker setup-qemu-action v4.4.0 ([`a265611`](https://github.com/jovalle/watchtower/commit/a26561187dc70a20a52926b1bb6a8832bcf96814))
- **deps:** Update semantic-release monorepo ([`5d56a4f`](https://github.com/jovalle/watchtower/commit/5d56a4fd63b55771bd203945948984a2ae424368)) by @renovate[bot]

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.2.0
```

**Full Changelog**: [`v2.1.2...v2.2.0`](https://github.com/jovalle/watchtower/compare/v2.1.2...v2.2.0)

<sub>23 commits · 1 day since v2.1.2</sub>

## [2.1.2](https://github.com/jovalle/watchtower/compare/v2.1.1...v2.1.2) (2026-11-30)

### 🐛 Bug Fixes

- **deps:** Update lifecycle to v2.11.1 ([`c0dcf3f`](https://github.com/jovalle/watchtower/commit/c0dcf3f324fbf3480437d59d66323a53b973944f)) by @renovate[bot]
- **deps:** Update dependency androidx.compose:compose-bom to v2026.11.01 ([`09cf998`](https://github.com/jovalle/watchtower/commit/09cf998a437ddd698b3fb7ae856832ab972b7e34)) by @renovate[bot]

<details>
<summary><strong>🔧 Maintenance</strong> (3)</summary>

- **deps:** Update dependency node to v26 ([`42be85f`](https://github.com/jovalle/watchtower/commit/42be85fffdd023b008d074753fb2bc9d4ca85eaf)) by @renovate[bot]
- **deps:** Update dependency typescript to v7 ([`f1ded15`](https://github.com/jovalle/watchtower/commit/f1ded15e6ee1998d7a6ac7ac3ab56ea6720d98f1)) by @renovate[bot]
- **deps:** Resolve upgrade compatibility and retire the dashboard ([`722a269`](https://github.com/jovalle/watchtower/commit/722a2696f095fea14ee922dc4d624b5ee6e7db4f))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.1.2
```

**Full Changelog**: [`v2.1.1...v2.1.2`](https://github.com/jovalle/watchtower/compare/v2.1.1...v2.1.2)

<sub>5 commits</sub>

## [2.1.1](https://github.com/jovalle/watchtower/compare/v2.1.0...v2.1.1) (2026-11-30)

### 🐛 Bug Fixes

- **deps:** Update dependency org.jetbrains.kotlinx:kotlinx-serialization-json to v1.13.0 ([`27fb5a1`](https://github.com/jovalle/watchtower/commit/27fb5a11f5773885d706b996a1776937b6638d49)) by @renovate[bot]

<details>
<summary><strong>🔧 Maintenance</strong> (13)</summary>

- **deps:** Update actions/setup-java action to v6.3.0 ([`e99096a`](https://github.com/jovalle/watchtower/commit/e99096a477af168dd1930f1434517fbd77e737ae)) by @renovate[bot]
- **deps:** Update gradle to v9.9.3 ([`6ef816a`](https://github.com/jovalle/watchtower/commit/6ef816af5f2f74ccde3aae27979afe76fe389ae7)) by @renovate[bot]
- **deps:** Update dependency com.android.application to v9.5.3 ([`fdc77d5`](https://github.com/jovalle/watchtower/commit/fdc77d5c13f5bdd83d249a8cb98be7f5e1fb4e53)) by @renovate[bot]
- **deps:** Update gradle/actions action to v6.4.1 ([`fd45d7e`](https://github.com/jovalle/watchtower/commit/fd45d7e6844a557ee04da81324d06b4bd844311c)) by @renovate[bot]
- **deps:** Update dependency @testing-library/jest-dom to v8 ([`5c956aa`](https://github.com/jovalle/watchtower/commit/5c956aaafadfa4e023ec3932191fd939ae8c80ca)) by @renovate[bot]
- **deps:** Update dependency conventional-changelog-conventionalcommits to v10 ([`03fdd62`](https://github.com/jovalle/watchtower/commit/03fdd625c96430fd2e37dca2fbf0f24db689a5dc)) by @renovate[bot]
- **deps:** Update dependency java-jdk to v25 ([`24bc2e0`](https://github.com/jovalle/watchtower/commit/24bc2e0d72b573b735e1beab52da2ed79bb9a6d9)) by @renovate[bot]
- **android:** Integrate the JDK 25 workflow update ([`651ecfa`](https://github.com/jovalle/watchtower/commit/651ecfa8e8967d9f7b1deace8b6ba657e61d4657)) in [#38](https://github.com/jovalle/watchtower/pull/38)
- **deps:** Update dependency jsdom to v31 ([`36d53e7`](https://github.com/jovalle/watchtower/commit/36d53e77c3de8d12d95f94fb92446b4367aaa5c7)) by @renovate[bot]
- **deps:** Integrate the jsdom 31 lockfile ([`29f60a8`](https://github.com/jovalle/watchtower/commit/29f60a819fddf670b924108b800dadea67119bf6)) in [#39](https://github.com/jovalle/watchtower/pull/39)
- **deps:** Update dependency lint-staged to v17 ([`55bde62`](https://github.com/jovalle/watchtower/commit/55bde6206a9460613b9309dc2d328db9e6f0396b)) by @renovate[bot]
- **deps:** Integrate the lint-staged 17 lockfile ([`59ccf3e`](https://github.com/jovalle/watchtower/commit/59ccf3eb0239f2570c49be426b5f4752b3a82f66)) in [#40](https://github.com/jovalle/watchtower/pull/40)
- **deps:** Align web tooling requirements ([`24f85a7`](https://github.com/jovalle/watchtower/commit/24f85a7ace5c3d814a8be1adc7af26fc16bc3502))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.1.1
```

**Full Changelog**: [`v2.1.0...v2.1.1`](https://github.com/jovalle/watchtower/compare/v2.1.0...v2.1.1)

<sub>14 commits</sub>

## [2.1.0](https://github.com/jovalle/watchtower/compare/v2.0.0...v2.1.0) (2026-11-30)

### 🚀 Features

- **android:** Open Plex pairing on first launch ([`9613cd5`](https://github.com/jovalle/watchtower/commit/9613cd5b03c0ce45c109e9c6b0b13ca2db183f64))
- **web:** Add stable Android APK download ([`ded056a`](https://github.com/jovalle/watchtower/commit/ded056aebf0602e593f6c791c8a5d6620813ff8e))

### 📚 Documentation

- **android:** Document the stable APK download ([`f3caef9`](https://github.com/jovalle/watchtower/commit/f3caef9969e9da4924c2eac06c512c7601dad565))
- **android:** Add the verified Downloader code ([`ec08c33`](https://github.com/jovalle/watchtower/commit/ec08c3322b936cb4c83d19994bbf98308a842694))
- **android:** Clarify server setup on current builds ([`a3155fb`](https://github.com/jovalle/watchtower/commit/a3155fb8871f33e208f0cd1bf8183eee999d08ef))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.1.0
```

**Full Changelog**: [`v2.0.0...v2.1.0`](https://github.com/jovalle/watchtower/compare/v2.0.0...v2.1.0)

<sub>5 commits</sub>

## [2.0.0](https://github.com/jovalle/watchtower/compare/v1.9.0...v2.0.0) (2026-11-30)

> [!WARNING]
> **Breaking changes.** Review these before upgrading.
>
> - **repo:** The web app now lives in apps/web and the Android project in apps/android. Build the image with apps/web as the Docker context, run Compose from apps/web, and install dependencies there with Bun; the unused npm lockfile is gone. `just dev` is now `just serve`, and Husky is replaced by .githooks. Paired devices and the /api/v1 contract are unaffected.

### 🚀 Features

- **android:** Add the phone interface with casting and offline downloads ([`b0167a9`](https://github.com/jovalle/watchtower/commit/b0167a9ee246be9540f139aea444bc885bf61a60))

  The same APK now runs on Android phones. Devices without the leanback feature get a touch interface with the catalog, discovery, player, Watch Together, settings, and picture-in-picture, and appear in the phone launcher.

  Phones can cast to Google Cast receivers through a local relay that serves the negotiated playback, and save movies and episodes for offline viewing from a Downloads screen.

- **android-tv:** Rebuild the TV interface on the Luma design ([`939aaee`](https://github.com/jovalle/watchtower/commit/939aaee09c8b957b5e2e595e16d68a4d5337eb5f))

  Replace the original TV shell and catalog screens with Luma: a new app shell, navigation rail, cards, and theme, with screens for home, library, details, discover, lists, search, services, settings, pairing, the player, and Watch Together.

  TVs can host and join Watch Together rooms with the shared protocol, clock sync, and chat, and invite links open the app. The player gains chapters, recap and credits markers, the full season queue, and offline playback, and a token-protected LAN endpoint lets local tools control it. Contract fixtures cover the new chapter, rating, and playback fields.

- **native:** Add lists, playlists, discover, and notifications ([`e97f819`](https://github.com/jovalle/watchtower/commit/e97f819e5f4e36a44b6ca936751e8792dc165155))

  Add Watchtower Lists with items, reordering, and private, shared, or collaborative visibility, Plex playlist creation and deletion, a Discover feed, and a notifications inbox to the native API. Requests can be cancelled and issues commented on, resolved, or reopened.

  Extend the shared contract, session, settings, and Seerr integration code these routes rely on, and pair Android phones alongside TVs on the device link page.

- **native:** Sync member ratings and expose chapters and season queues ([`4a544cb`](https://github.com/jovalle/watchtower/commit/4a544cb779f12524ea42ba665d9f1e08ee326285))

  Show other Watchtower members' Plex ratings on title details and keep them in sync with each member's Plex userRating. Playback descriptors and media details now carry chapters, recap markers, and the full season as a play queue. Add media extras, active stream diagnostics, and a Cast playback target, and accept Android phones when pairing.

- **rooms:** Add the Watch Together coordinator and room API ([`da1e563`](https://github.com/jovalle/watchtower/commit/da1e563b9a079e25cf11ca2e8374cbde073918b1))

  Coordinate Watch Together rooms on the server with a versioned protocol, a shared clock at /api/v1/clock, and routes for rooms, commands, events, presence, invites, friends, history, diagnostics, and the active-room lobby. Rooms carry their own chat stream and can be joined by code.

  Pausing captures each viewer's confirmed position and resumes from the earliest one, small drift is corrected with playback speed, and stalls get one coordinated restart before the host decides how to continue. The instance endpoint now advertises room support.

- **web:** Add Watch Together rooms, chat, and invitations ([`2ff99b6`](https://github.com/jovalle/watchtower/commit/2ff99b6999cf89863d07500024d37689dae46dd5))

  Add room pages with a player panel, floating reactions, and room history, invite landing pages with QR codes, and joining by code. Watch Together chat at /chat/:code works from phones and browsers, including for guests who aren't signed in to Plex.

- **web:** Add profiles, the intro page, and release-channel branding ([`9543c0f`](https://github.com/jovalle/watchtower/commit/9543c0f098b0a052a4bcc22265399fdb38bcbc5c))

  Let viewers set a nickname and choose from bundled avatars in a new Profile section of Settings. Rewrite the /intro landing page, stream server rendering through a custom entry, and serve the Android app links file so room invites open the app.

  Official images built by the release workflow use the Watchtower branding, while other builds show starred icons. The player gains the Watch Together panel, home rows and other app-authored labels use title case, and the header, cards, Seerr pages, voting, and settings get matching layout updates.

### 🐛 Bug Fixes

- **player:** Keep picture-in-picture active across navigation ([`5685a8a`](https://github.com/jovalle/watchtower/commit/5685a8a7f9ee8473ffe01ff1d575b4ed2148568d))

  Move picture-in-picture handling into a shared controller owned by the app layout, so leaving the watch page keeps the floating video playing instead of tearing it down with the route. The install prompt and error layout no longer interrupt an active picture-in-picture session.

### ♻️ Refactoring

- **repo:** Move the web and Android apps under apps/ **[breaking]** ([`b660f28`](https://github.com/jovalle/watchtower/commit/b660f28ab9bb28adc4b21bd26d9050b4943f7008))

  Move the Remix app, its tests, public assets, and build configuration into apps/web, the Gradle project into apps/android, and the Android release scripts into apps/android/scripts/release. CI, release, the Makefile, and the justfile now run from the new paths, and the pre-commit hook moves from Husky to .githooks.

### 📚 Documentation

- Describe the 2.0 layout and the Android app ([`43d853d`](https://github.com/jovalle/watchtower/commit/43d853d311dafd190dcb76c60e477e58fde8db88))

  Document the apps/web, apps/android, and contracts layout, the `just serve` and device commands, and the single Android APK for TVs and phones, including phone deployment. Add the UI copy rules for agents and new Android and Watch Together screenshots.

- Remove the retired design notes and handoffs ([`7a556ba`](https://github.com/jovalle/watchtower/commit/7a556ba1087e3d37ab4e15d1e2ec371a9ce4bc1c))

  Drop the design notes, agent handoffs, plans, specs, and recorded evidence under docs/. They are no longer maintained; the app READMEs describe the current layout and workflows.

<details>
<summary><strong>🔧 Maintenance</strong> (3)</summary>

- **native:** Check the shared contract fixtures from the web suite ([`f4392ee`](https://github.com/jovalle/watchtower/commit/f4392ee17c721248b69911100ef1e7fe1f6fee2e))
- **android:** Add Shield, phone, emulator, and two-device scripts ([`06c73f4`](https://github.com/jovalle/watchtower/commit/06c73f444e8c4770ad2205f7d598065bc8e560bc))
- **release:** Pin semantic-release for Node 24 ([`8d1f26a`](https://github.com/jovalle/watchtower/commit/8d1f26a9231d8e07a2d42f0bd54717d7b20902d3))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:2.0.0
```

**Full Changelog**: [`v1.9.0...v2.0.0`](https://github.com/jovalle/watchtower/compare/v1.9.0...v2.0.0)

<sub>14 commits · 23 days since v1.9.0</sub>

## [1.9.0](https://github.com/jovalle/watchtower/compare/v1.8.1...v1.9.0) (2026-11-07)

### 🚀 Features

- **android-tv:** Join and host Watch Together rooms ([`b09a5f8`](https://github.com/jovalle/watchtower/commit/b09a5f818eb35517d898ea4f645f605691d8cdcb))

  Kotlin client for the Watch Together room API (no local coordinator): protocol models checked against the WT fixtures, clock sampling and reconciliation ported from sync.ts, retried mutations, SSE with staleness recovery, and a RoomManager that ends on leave, terminal events or any identity change. In a room every transport intent, including MediaSession and remote keys, becomes a host-only room command; automatic skip/next are denied and the host requests auto-advance at credits like the web player. Presence reports the native playback id, claims readiness only at the room target and replaces streams as replacingSource. Adds details/drawer entry points, a lobby with invite QR (fragment link), invite entry and watchtower://join links.

- **android-tv:** Validate room snapshots like WT's parseSnapshot ([`643b017`](https://github.com/jovalle/watchtower/commit/643b0175d8783c3d71b769238d6fafc191bd1e2c))
- **android-tv:** Collections, playlists, ratings, requests and preferences ([`02d5c78`](https://github.com/jovalle/watchtower/commit/02d5c78dcb8fd80db0f312e96c19a00c833942ec))

  Adds library collections and playlists (paged; add from details, remove with confirmation), a D-pad rating control with rollback, Seerr request availability/requests and issue reports behind features.requests, paging for seasons and episodes beyond 100, server and device-local playback preferences, localized room errors, and focus restoration. Identity changes drop stale results and reload for the new profile.

- **android-tv:** Expand browsing and playback experience ([`d6b3e6a`](https://github.com/jovalle/watchtower/commit/d6b3e6a3ec0c4162a32a48acc6eaee6c3fa18169))
- **integration:** Accept Android TV device sessions on Watch Together routes ([`e198a42`](https://github.com/jovalle/watchtower/commit/e198a4295b0e3bc43ff580f8ffd50a03da509b34))

  Bearer room requests resolve through the native principal (identity version required, no cookie fallback, CSRF proof only for cookie requests); rooms advertise the WATCH_TOGETHER rollout switch; revoking, signing out or switching the profile of a TV ends its memberships. Adds native bearer room integration tests.

- **integrations:** Prefer Seerr environment configuration ([`7345470`](https://github.com/jovalle/watchtower/commit/734547060be92290a56f4ca6bf32b71458fad806))
- **native:** Add device pairing, bearer principals and the v1 JSON facade ([`ae2c404`](https://github.com/jovalle/watchtower/commit/ae2c4042f9241306ce34397c913487aa71ef0bf2))

  Browser-approved pairing with lost-response replay, sealed server-side Plex credentials, identity-versioned bearer principals, catalog/playback routes, device-scoped playback sessions and a shared HLS proxy core. Includes a fake Plex harness for isolated TV end-to-end runs.

- **native:** Notify listeners when a device identity ends ([`c387da2`](https://github.com/jovalle/watchtower/commit/c387da2d18fe9f7034b9e1307bc1441d76730456))

  Revocation and profile replacement emit (userId, deviceSessionId) so dependent state such as Watch Together memberships can be released without coupling the device store to rooms.

- **native:** Expand Android TV catalog and playback services ([`110c071`](https://github.com/jovalle/watchtower/commit/110c071c581cde1371baca40893301f3317aac01))
- **rooms:** Freeze room protocol v1 and per-device playback scope ([`e5b3eee`](https://github.com/jovalle/watchtower/commit/e5b3eeebe5ecd3b356be1eb07c2eba003cef69dd))
- **rooms:** Add authenticated room coordinator, API and SSE ([`91b7aef`](https://github.com/jovalle/watchtower/commit/91b7aefb8da7cf8c43c7b914d850d94e5213a716))
- **rooms:** Add web room UI and synchronized player adapter ([`3080761`](https://github.com/jovalle/watchtower/commit/30807616740439230beb70350619221a2bc62f02))
- **tv:** Freeze the native API v1 contract and scaffold the Android TV app ([`eb823ef`](https://github.com/jovalle/watchtower/commit/eb823ef892ab8af182a603ff5d030a59da0843db))

  Pin AGP 9.4.1, Gradle 9.8.0 (verified wrapper), Kotlin 2.4.20, Compose for TV and Media3 1.11.1. Adds golden JSON fixtures shared by the server and Kotlin tests, the Kotlin DTOs and API client, Keystore-encrypted credential storage, and the pairing and identity session manager.

- **tv:** Add per-profile local playback preferences ([`7a19103`](https://github.com/jovalle/watchtower/commit/7a191035eeb4b2aa044c0ad8a33b58331591ae75))
- **tv:** Add pairing, profiles, catalog, search, settings and Watch Next UI ([`707d7d8`](https://github.com/jovalle/watchtower/commit/707d7d8da5a0e2d3a1b396dcbc61060b95de1dd3))
- **tv:** Add the Media3 player with absolute timeline, tracks, progress and MediaSession ([`bce6f89`](https://github.com/jovalle/watchtower/commit/bce6f8931220eb402d7a939bd0ef0a43cbaafe56))

  One ExoPlayer per player destination on a SurfaceView, authenticated same-origin data sources, multipart and HLS timeline mapping, sequenced progress with stop cleanup, local/replacement track and quality changes, markers and next-episode countdown, bounded decoder fallback, and a gated MediaSession.

### 🐛 Bug Fixes

- **android-tv:** Run the room observation tick ([`37284d9`](https://github.com/jovalle/watchtower/commit/37284d92c133baa775f9c096e7f17446bff6cb4e))

  The first tick compared elapsedRealtime against Long.MIN_VALUE, which overflows, so drift correction, readiness re-evaluation, presence observation and host auto-advance never ran while playing. Found by the room E2E (TV stayed 4.7 s behind the room anchor). Adds opt-in tracing to the E2E driver.

- **android-tv:** Keep the navigation rail from covering the screen ([`243c5dd`](https://github.com/jovalle/watchtower/commit/243c5ddd19e5a969c5df85711f584336ddd8bdc1))

  fillMaxSize() before width() fixed the rail to the full width, squeezing every screen (home, details, lobby, player) into a 48 px column and out of the accessibility tree. Found by the room E2E; adds a layout regression test (fails at 960 dp before the fix).

- **android-tv:** Compensate seek latency on room hard seeks ([`6c58596`](https://github.com/jovalle/watchtower/commit/6c58596549e24046d1aea98f42f2646979988f3f))

  A TV rebuffers after seeking, so a hard seek to the room target resumed ~600 ms behind and rate correction took ~40 s to close it. Hard seeks during room playback now land ahead by the measured seek-to-ready time (capped at 2 s). The E2E driver selects TV controls with D-pad focus instead of touch.

- **android-tv:** Focus Play when details open ([`b0e652c`](https://github.com/jovalle/watchtower/commit/b0e652c8867e9e6fd5ed7d1acb05c47c82852417))

  On Android TV 12 (API 31) the details screen started with no focused control, so the first D-pad press did nothing visible. The E2E driver now also presses to establish focus and can trace focus moves.

- **android-tv:** Keep room playback fail-closed and room-authoritative ([`5aed84e`](https://github.com/jovalle/watchtower/commit/5aed84ef6c92f87346ab976ed3d4495f03f5892c))

  Room routes without an active session recover once and otherwise show an exit-only terminal view (never solo playback). Leaving the lobby, replacing a room or starting solo playback leaves the membership. User stream replacements wait for a replacingSource presence acknowledgement. Audio focus loss, becoming-noisy, suppression and activity stop mark the TV unready and stop reconciliation (decoders are released while stopped). Only membership/identity-ending errors end the session; presence 429 retries the latest observation. Guests no longer see countdown actions; terminal events release the player. Player overlays take and trap focus and restore the opener.

- **android-tv:** Scrollable drawer, focus, wrapping actions and release metadata ([`1b8ee3c`](https://github.com/jovalle/watchtower/commit/1b8ee3ce019e5baf182feee0b274ce2617983ba3))

  The drawer scrolls with focus and exposes full labels; details and settings actions wrap at large font scales; Home, Search, Settings, server entry and profiles take deterministic initial focus and Home restores its card; process-restored deep links are kept (saved state stores only a digest); discarding a stored or active identity emits one IdentityChange so identity-scoped cleanup runs; submitted PINs are cleared; backup and device-transfer are excluded on all API levels; versionCode/versionName come from Gradle properties or environment with validation; CI adds lintRelease and names the unsigned AAB explicitly.

- **auth:** Offer retry after incomplete Plex sign-in ([`a5b06b4`](https://github.com/jovalle/watchtower/commit/a5b06b460f65b3aa1409f343db1059e1dd713b1d))
- **cache:** Restrict public files to cached logos ([`fcc9305`](https://github.com/jovalle/watchtower/commit/fcc9305f597b66c3ac38f25efee02a4dc3e96ec3))
- **docker:** Include server client IP resolver ([`c4bd1f0`](https://github.com/jovalle/watchtower/commit/c4bd1f06440b3d0db3e9afb7044327d44999bd40))
- **landing:** Clarify access and expose FAQ state ([`6246aa5`](https://github.com/jovalle/watchtower/commit/6246aa55c761265ce3ab2f24bf003c27247b93ab))
- **library:** Clear all filters in one navigation ([`036d210`](https://github.com/jovalle/watchtower/commit/036d2102713c53b2006a6ee8f30347c354302de4))
- **library:** Prevent duplicate alphabet clicks ([`54b3ed5`](https://github.com/jovalle/watchtower/commit/54b3ed528193959b16341db15e2588da56fe2759))
- **library:** Allow remote focus through alphabet ([`1f2e6d1`](https://github.com/jovalle/watchtower/commit/1f2e6d10493ea8b831ce91f0ad4c2d71cd1cf845))
- **native:** Harden re-verification, pairing bounds, HLS rewriting and playback decisions ([`b2f4622`](https://github.com/jovalle/watchtower/commit/b2f4622aa89147b8a297b2f9c076551ea5f79844))

  Distinguish plex.tv denial from outages, bound pairing memory, recover failed claims, normalize Plex codec names, fix subtitle delivery by transport, stop replaced transcoders, populate adjacent items and autoplay, return JSON 405/404 for native routes, and extend the fake Plex harness with shows, multipart and MKV media.

- **native:** Enforce PIN limits, stale verification and queued-write rechecks ([`ffd642f`](https://github.com/jovalle/watchtower/commit/ffd642fa61d402b1369d612b04d0d5dbc6c6f0ba))

  Protected-profile PIN attempts are serialized and blocked before reaching Plex after five failures; plex.tv verification writes are compare-and-swap on the verified token, identity version and profile so a concurrent profile switch can never receive the previous profile's server token; queued timeline/stop writes recheck the principal right before the Plex call; pairing limits key on the socket peer unless TRUST_PROXY names trusted proxies (forged X-Forwarded-For no longer bypasses them). Tests wait for queued device-store writes before removing their data directory.

- **player:** Integrate room controls with audited playback UI ([`70c0c81`](https://github.com/jovalle/watchtower/commit/70c0c81117308b7b118e6f396790394e1d0f0728))
- **rooms:** Keep media attached across room snapshots and bound SSE heartbeats ([`5d8d43f`](https://github.com/jovalle/watchtower/commit/5d8d43f972ade0d9feb8eced679e0a0c8ac377ea))
- **rooms:** Stop transcode reload chase and report paused buffering recovery ([`65bab2f`](https://github.com/jovalle/watchtower/commit/65bab2f03d26b886af6215977b660d40c5c8194c))

  A fresh room source is already opened at the room position, so reconcile no longer reloads it for load-time drift; it reloads only once the source is aligned or when the room seeked during the load. A paused room never fires playing, so canplay now clears buffering and re-reports readiness.

- **rooms:** Keep the room client connected after non-terminal command rejections ([`ce6c55f`](https://github.com/jovalle/watchtower/commit/ce6c55fead38c84a956ab17dfb4d55ffc3598b1e))

  not_host, no next episode, rate limits and upstream errors now drop only that intent; not_found re-reads the room to tell a missing room from a missing next item. A connection that fails terminally shows its reason instead of a stale notice.

- **rooms:** Keep the room panel clear of player menus ([`52cd9e3`](https://github.com/jovalle/watchtower/commit/52cd9e332c28a24eb527bb3e5482bde36b5491b9))

  Dock the panel top-left, collapse it while playing, and keep the live status, next-episode countdown and ready gesture visible when collapsed. Hide it behind terminal overlays.

- **rooms:** Coalesce host seek bursts and keep outgoing media inert ([`aa4394f`](https://github.com/jovalle/watchtower/commit/aa4394fb057a776b03298318ef75709890655c31))

  Relative host seeks within 250 ms become one room seek, so key repeat no longer floods commands and members. Once the room moves to another title, the outgoing player pauses and stops aligning, claiming readiness and auto-advancing, instead of racing the route with a reload of the old title.

- **rooms:** Resend throttled presence instead of reconnecting ([`dfc2648`](https://github.com/jovalle/watchtower/commit/dfc26485b628d62354149f202739d1b65fee9094))

  Presence is latest-state, so a 429 schedules one resend of the newest report instead of tearing down the event stream.

- **rooms:** Keep playback armed when room play() is interrupted ([`9e6c142`](https://github.com/jovalle/watchtower/commit/9e6c142978f4b695ae162c9a28dd4e22a5523e08))

  Only NotAllowedError means autoplay was refused; an AbortError from a pause, seek or reload no longer disarms the member for the next title. Ended media stays at the end while the room runs out the title instead of play() restarting it from 0.

- **rooms:** Close authorization, media identity and retry gaps from review ([`d577c12`](https://github.com/jovalle/watchtower/commit/d577c123dd9a7f723bcbeb2d6012392ecc8778e7))

  Next-item access is re-checked when members join during authorization; departed members no longer affect the advance. Room members stream only the room's exact media and part, and revalidation removes members whose Plex media changed. Identical command retries get their cached result before phase and rate checks, and membership history is bounded.

- **rooms:** Validate nested snapshot media and participant fields ([`f819e95`](https://github.com/jovalle/watchtower/commit/f819e95a74c32946fd69c8fe11dc5f903f76b5e8))
- **rooms:** Recover from a failed first contact and a refused source replacement ([`9b93751`](https://github.com/jovalle/watchtower/commit/9b937516f860c68c321962e4200049d0feb4f131))

  A failed first clock or room read enters the reconnect loop instead of staying connecting. When a source replacement is not acknowledged the player restores its prior presence and re-claims readiness, and a pending coalesced seek is dropped when the room media generation changes.

- **rooms:** Make takeover and terminal overlays modal ([`8cac652`](https://github.com/jovalle/watchtower/commit/8cac6527fc0a9184a4180c19a9e2c5c263615f2b))

  Both alertdialogs set aria-modal and keep Tab inside the overlay so covered player controls are unreachable.

- **rooms:** Keep solo playback sessions in their original scope ([`a742e2c`](https://github.com/jovalle/watchtower/commit/a742e2c87fc44b497d7e3b5761cb39902da1b0f4))

  Only room playback sessions are scoped to the device cookie; solo sessions keep the pre-feature shared per-account scope, so solo replacement ordering is unchanged.

- **rooms:** Start and resume from the held position ([`5a2aca1`](https://github.com/jovalle/watchtower/commit/5a2aca135049cdac0ddcada8374ae14b976736e7))

  play switched the phase to playing before reading the held position, so the lobby or pause wait was added to the new anchor and everyone jumped forward. Reported by the Android TV room E2E.

- **search:** Report provider failures ([`b8398e9`](https://github.com/jovalle/watchtower/commit/b8398e986333dadada932302730cfc09a33fb5bb))
- **trailer:** Use an accessible modal dialog ([`3ff8f00`](https://github.com/jovalle/watchtower/commit/3ff8f00e898e035c9a791271051f0e29e258296b))
- **tv:** Declare speech recognizer package visibility for voice search ([`fb284a2`](https://github.com/jovalle/watchtower/commit/fb284a2fea3d84a7acb6b4fe8eb7889b012c9041))
- **tv:** Gate automatic skip/next and every MediaSession path, and capture the final position before release ([`6a9bdcd`](https://github.com/jovalle/watchtower/commit/6a9bdcd90c25866d1f3b4b73fe77fe140d03f6a2))

  Auto-skip and autoplay-next now pass the transport authority, MediaSession setPlayWhenReady/next/previous/default-position calls route through the intent gate, media-swapping and speed commands are withheld, the final stop no longer reads a released player off its thread, and sidecars attach only to their part.

- **ui:** Preserve completed layout consistency audit ([`0b6b207`](https://github.com/jovalle/watchtower/commit/0b6b207279c4b1f9169643b1c9c81b0386b0e974))

### ⚡ Performance

- **home:** Stream optional rows and logos ([`06f3a94`](https://github.com/jovalle/watchtower/commit/06f3a949dcbf0da2a837b3326eaf6a8f04b1caa9))
- **library:** Paginate results and reuse bounded indexes ([`bf31df6`](https://github.com/jovalle/watchtower/commit/bf31df69a4c7a0bbe2cad53aa53e883a6890af78))
- **library:** Page and merge Plex results upstream ([`301a62b`](https://github.com/jovalle/watchtower/commit/301a62b3a5059b3d252f65800f82be75474d1bb7))

### ♻️ Refactoring

- **android-tv:** Finalize standalone feature workspace ([`03e6f83`](https://github.com/jovalle/watchtower/commit/03e6f83a065954b1c240100bd52fdbe7d172c1d5))
- **playback:** Share the device-scoped session API with Watch Together ([`cbc0f73`](https://github.com/jovalle/watchtower/commit/cbc0f7309dfa3c0929b74fcb0e8faa88e1966119))

  Adopt the scope parameter and field from work/watch-together (0d0033e) for web sessions and scope native sessions to their device session, so both tracks order replacements per device through one generation key.

### 📚 Documentation

- **android-tv:** Record E2E, release, 16 KB and signing evidence ([`f3854f3`](https://github.com/jovalle/watchtower/commit/f3854f362e86e5ab6a7b65d5e38432fc5084e680))

  Sanitized results from the combined room E2E (Google TV API 36 and Android TV API 31 emulators), artifact checksums and badging, native-library 16 KB audit, release launch smoke on API 31/36/16 KB emulators, and the upgrade/signing compatibility check, plus the audit and smoke scripts that produce them.

- **android-tv:** Developer guide, acceptance matrix and release procedure ([`6cc5146`](https://github.com/jovalle/watchtower/commit/6cc5146a9c9e36b4b1a4186ca194f710dd198f52))

  README covers build, test, local harness, versioning, signing variables and sideload upgrades. ACCEPTANCE maps TV-01..TV-32 and TVT-01..TVT-15 to commits, tests and evidence with conservative statuses, environment, commands, review dispositions, Watch Together hand-offs and blocked gates. RELEASE covers signing without secrets, cross-channel signing with Play App Signing, the Play TV requirement review, privacy inventory, reviewer access, checklist, rollback and API compatibility.

- **android-tv:** Record final combined runs against Watch Together 56c333e ([`800f5f0`](https://github.com/jovalle/watchtower/commit/800f5f00826544da7a51ff50a8ad50204bad2518))

  Watch Together fixed the play-anchor jump (5a2aca1); with it merged the API 31 sync check passes. Final results: Google TV API 36 27/27, Android TV API 31 13/14 with the details-focus failure after scenario A left open.

- **handoffs:** Add the Watch Together and Android TV handoff pack ([`f50565e`](https://github.com/jovalle/watchtower/commit/f50565e39486c4cb99bc3279ce1a51318ffab34d))
- **handoffs:** Add web and Android TV handoff pack ([`c73cca2`](https://github.com/jovalle/watchtower/commit/c73cca2e07658aca8430cdb145efb4c430313af8))
- **rooms:** Add local Watch Together acceptance harness ([`dd2c798`](https://github.com/jovalle/watchtower/commit/dd2c798d5433e33bd12bebe87d715f7fb4956aed))
- **rooms:** Capture presence, commands and screens in the browser harness ([`5632be5`](https://github.com/jovalle/watchtower/commit/5632be51f7f9d59879867ca1b9451aaa5112e5e8))

  Failed steps record each viewer's panel and terminal text; runs keep presence reports, command results and player console lines. WT-16 reports the startup owner-token check separately, and WT-08 rewinds before the late join so it happens mid-title.

- **rooms:** Isolate harness ports and refuse to share them ([`7335e71`](https://github.com/jovalle/watchtower/commit/7335e71f347ee4d5caea1870558cd655c4565092))

  Another local harness also listened on 32499, so a failed synthetic Plex start let Watchtower talk to it. Ports are now overridable, the synthetic Plex default moves to 32519, and run.mjs aborts when a port is taken or server.json points elsewhere.

- **rooms:** Add the Watch Together user guide and README entry ([`afaf945`](https://github.com/jovalle/watchtower/commit/afaf945fdd04ed82f60894a75ab8fcae63965fea))

  Covers starting and joining rooms, host and personal controls, buffering and reconnect behavior, leaving, unsupported cases and troubleshooting; the README adds the feature, links and the WATCH_TOGETHER variable.

- **rooms:** Record acceptance evidence, operations and shared-contract dependencies ([`9ecccc7`](https://github.com/jovalle/watchtower/commit/9ecccc78ee2c4cb56713d0337f83cd641c3489be))

  ACCEPTANCE.md maps every WT and WTT ID to observed results, commands, environment and artifacts, with remaining live gates. OPERATIONS.md covers single-process limits, proxy requirements, diagnostics and rollback. DEPENDENCIES.md records the frozen v1 contract, Android boundaries, client lessons and merge order.

- **rooms:** Assert start and resume position continuity in the browser harness ([`00672e4`](https://github.com/jovalle/watchtower/commit/00672e423c2a240eca3cc250b085f11f6b545169))
- **rooms:** Update acceptance evidence to the final code commit ([`56c333e`](https://github.com/jovalle/watchtower/commit/56c333eb717b6c9afb18fb8005fd89d2fd9f1c9d))

  Records the final protocol and browser runs on 5a2aca1, the start/resume anchor defect, and the commits the Android integration branch still needs.

- Record security response and performance validation ([`d3986d4`](https://github.com/jovalle/watchtower/commit/d3986d4b4beed0919a091acb4a9d1f64bd84365d))
- Clarify integration playback verification ([`ba81688`](https://github.com/jovalle/watchtower/commit/ba81688ae578c947631b58a39f6e84b99fb9bd46))
- Correct 1.9.0 release notes [skip ci] ([`b10610f`](https://github.com/jovalle/watchtower/commit/b10610f6aecb49280f1bb071b5efa0de764fa478))

<details>
<summary><strong>🔧 Maintenance</strong> (13)</summary>

- Limit Vitest discovery to project files ([`45379e6`](https://github.com/jovalle/watchtower/commit/45379e602e0fe86ded2f262cf120699eaba8db22))
- **rooms:** Add adversarial security, race and failure coverage ([`953fa37`](https://github.com/jovalle/watchtower/commit/953fa378415f236c2af4b934a2fb71938f823774))
- **android-tv:** Expose Watch Together room fixtures to unit tests ([`daa8122`](https://github.com/jovalle/watchtower/commit/daa8122454875ae1ada7727a6128ac0f8d618be9))
- **android-tv:** Add OkHttp SSE for room event streams ([`851c2e8`](https://github.com/jovalle/watchtower/commit/851c2e8071e55f90d6a75824064f36176b755dab))
- **tv-e2e:** Drive TV room journeys against a combined server ([`d032a8f`](https://github.com/jovalle/watchtower/commit/d032a8fa4745d8daabf4aab0577e89299659441b))
- **android-tv:** Keep the room fixture byte-identical to Watch Together's ([`3642f4e`](https://github.com/jovalle/watchtower/commit/3642f4e02f1a5e144de4a6ccef9a9ca60ba56d27))
- **tv-e2e:** Fall back to key events where media_session dispatch is unavailable ([`23a06b3`](https://github.com/jovalle/watchtower/commit/23a06b3197ac2d07d8de267a40dca60d5602d120))
- **android-tv:** Keep the E2E credential hook out of connected suites ([`3846fbd`](https://github.com/jovalle/watchtower/commit/3846fbd0d199b4ddd2568447b64f9c60f57921a9))
- **android-tv:** Test, lint and build the TV app ([`389c329`](https://github.com/jovalle/watchtower/commit/389c329eecd771221f640480ef2190ca6b1c8bb0))
- **tv-e2e:** Package artifacts and check upgrade/signing compatibility ([`674c37c`](https://github.com/jovalle/watchtower/commit/674c37c7c6e916b028d90fff61dfe62d3d27b9ea))
- **tv-e2e:** Wait for room conditions instead of fixed delays ([`a7b223b`](https://github.com/jovalle/watchtower/commit/a7b223b6e341ac2fe1b66d422746d4557970eb74))
- **android-tv:** Publish signed APK with releases ([`c2d29d8`](https://github.com/jovalle/watchtower/commit/c2d29d864ca78ab16f237176ee32b8f2bc919eb6))
- **android-tv:** Use isolated signing project ([`dd3fbc0`](https://github.com/jovalle/watchtower/commit/dd3fbc0c812a4ba4981b154e920892ef0304d2a2))

</details>

### merge

- Integrate main fixes into audited WIP ([`4802c39`](https://github.com/jovalle/watchtower/commit/4802c399e3a136010b8ec8cf487d810a13043ab5))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.9.0
```

**Full Changelog**: [`v1.8.1...v1.9.0`](https://github.com/jovalle/watchtower/compare/v1.8.1...v1.9.0)

<sub>84 commits · 41 days since v1.8.1</sub>

## [1.8.1](https://github.com/jovalle/watchtower/compare/v1.8.0...v1.8.1) (2026-09-27)

### 🐛 Bug Fixes

- **release:** Build Docker images from the release tag ([`2970654`](https://github.com/jovalle/watchtower/commit/297065454577d39f69bff53179b28f06f432cf45))

  The docker-publish job checked out the workflow_run head SHA, which predates semantic-release's version bump, so images tagged 1.8.0 shipped package.json 1.7.0 and npm's start banner reported watchtower@1.7.0. Check out the new release tag instead.

<details>
<summary><strong>🔧 Maintenance</strong> (2)</summary>

- **hooks:** Run the Vitest suite in pre-commit ([`7ff246a`](https://github.com/jovalle/watchtower/commit/7ff246a931f1114a21076261d863713c653c4099))
- **release:** Format .releaserc.json ([`8578769`](https://github.com/jovalle/watchtower/commit/8578769ae3273a5918910b769053d494c56c7ae6))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.8.1
```

**Full Changelog**: [`v1.8.0...v1.8.1`](https://github.com/jovalle/watchtower/compare/v1.8.0...v1.8.1)

<sub>3 commits</sub>

## [1.8.0](https://github.com/jovalle/watchtower/compare/v1.7.0...v1.8.0) (2026-09-27)

### 🚀 Features

- **a11y:** Move between cards with a remote or arrow keys and restore route focus ([`67f5774`](https://github.com/jovalle/watchtower/commit/67f577497888a766dc64a775e6f69961ee1be6c1))
- **details:** Play TMDB trailers in a modal ([`a0acb1d`](https://github.com/jovalle/watchtower/commit/a0acb1dfb065f76689f970435ec97b71163af9da))
- **home:** Use Plex continue watching hub and collapse duplicate versions ([`679fbb3`](https://github.com/jovalle/watchtower/commit/679fbb36aa9f7af43e7d032e5f8928401d969438))
- **home:** Add trending and promoted collection rows with per-user toggles ([`d208b3a`](https://github.com/jovalle/watchtower/commit/d208b3a80da918fed22f49856be96d700443c1fb))

  Home rows can be turned off individually. A library-only preference hides TMDB trending, search results, and recommendations.

- **nav:** Organize browsing into Watch, Discover and My Stuff with a personal Home ([`83e9ec6`](https://github.com/jovalle/watchtower/commit/83e9ec6dc0ed66d8b9fb535ad60778547337eb36))

  Movies, TV, New and Lists routes redirect to their new locations.

- **notifications:** Notify users when their Seerr requests change ([`6824d8f`](https://github.com/jovalle/watchtower/commit/6824d8f479bc85c518712abf4a640e60873881ad))
- **player:** Skip intro, next-episode countdown, and picture-in-picture ([`6efaf6c`](https://github.com/jovalle/watchtower/commit/6efaf6ca9f0acc855818dc809226f91822ed6f1b))

  Read Plex intro/credits markers and show a Skip Intro button, with an optional per-user auto-skip preference in settings. Offer the next episode (crossing seasons) with a 10s countdown during credits or at the end. Cache the plex.tv user lookup so loaders can read preferences cheaply.

- **player:** Direct-play files the browser can decode ([`a886665`](https://github.com/jovalle/watchtower/commit/a886665447da15cc3a5b0f6fd8067fcfa401cbd4))

  The browser reports its supported containers and codecs in a cookie. When the original file matches (and isn't Dolby Vision profile 5), the player streams it through the range-request proxy instead of Plex HLS, with the existing transcode fallback on errors. Mobile devices no longer always transcode when their browser can play the file.

- **player:** Switch audio and subtitle tracks ([`8544e95`](https://github.com/jovalle/watchtower/commit/8544e9544139ce090ec341c31b9c9ec00dc0b836))

  Track picks are saved per user on the Plex server, as Plex apps do, and the stream restarts at the current position. External SRT/VTT subtitles load in place as a WebVTT sidecar; embedded, styled, and image subtitles are burned in by Plex over HLS. Direct file playback falls back to HLS when the saved audio track isn't the file's default or a subtitle must be burned in.

- **plex:** Paginate library and watchlist reads and match titles by provider GUID ([`cf0b1d2`](https://github.com/jovalle/watchtower/commit/cf0b1d2ee1eca0765c814f5ed05f338c5db2bd45))

  /library/all?guid= does not match secondary GUIDs, so findByGuid scans paginated GUID metadata and shares the scan across concurrent lookups. Watchlist cache version 4 refreshes previously truncated snapshots.

- **search:** Add library and TMDB search with Cmd+K shortcut ([`b921956`](https://github.com/jovalle/watchtower/commit/b921956a4a46d6f703e2695882f4e8382c39c160))
- **seerr:** Request missing titles through Seerr ([`66697e1`](https://github.com/jovalle/watchtower/commit/66697e130de8c41f394c9b8d43942320c01c1db3))

  The server owner connects Seerr from Settings > Integrations (detect, test, save); the API key stays on the server. Titles not in the library open a request dialog, and requests are filed as the user's own Seerr account so Seerr permissions and quotas apply.

- **seerr:** Show 4K and season request state and add Requests and Issues pages ([`fc08eb7`](https://github.com/jovalle/watchtower/commit/fc08eb7c2b4e2b458231fb8da9e41f7428d8092f))
- **setup:** Configure the Plex server at /setup instead of environment variables ([`e95e05c`](https://github.com/jovalle/watchtower/commit/e95e05c429902694ee843f608c1785381890ccc0))

  The server URL, token and machine ID are saved under DATA_PATH/config by the Plex owner using the setup code from the startup log. Settings already imported server-config.server.ts, so the previous commit did not typecheck.

- **titles:** Open TMDB and IMDb titles on library detail pages by exact GUID ([`f156ebc`](https://github.com/jovalle/watchtower/commit/f156ebc8ee8545a5670053464e657a82c7d973ed))

  Watchlist entries no longer offer Play from a title and year match alone.

- **trakt:** Connect Trakt accounts and scrobble playback ([`09f181a`](https://github.com/jovalle/watchtower/commit/09f181aaa595e687e0a0ab3cbc761c4c12e4100f))

  The server owner adds Trakt app credentials under Integrations. Each user links their account with Trakt's device-code flow; tokens are kept server-side per user and refreshed automatically. Playback state changes reported to Plex are mirrored to Trakt scrobble start/pause/stop.

- **ui:** Add the Watchtower logo and toast confirmations in settings ([`bef205f`](https://github.com/jovalle/watchtower/commit/bef205f16189cd126d7a4539c44a7901b3f7a419))

### 🛡️ Security

- **security:** Keep Plex tokens out of the browser ([`b1db40a`](https://github.com/jovalle/watchtower/commit/b1db40a411b3c232c28c6180a830a37c68741c91))

  Details, lists, and watchlist loaders no longer return the Plex token or server URL. Watchlist and New & Popular images from Plex Discover load through /api/plex/discover-image, which attaches the user's plex.tv token server-side; caches holding the old token-bearing URLs are invalidated. The watchlist debug endpoint is limited to the server owner in development and no longer returns a token prefix.

### 🐛 Bug Fixes

- **images:** Restrict image proxy to image paths and allowed hosts ([`d309277`](https://github.com/jovalle/watchtower/commit/d309277a906f551f7e4d97cbe3e5593fd976de60))

  Unauthenticated requests used the admin PLEX_TOKEN for any path and appended it to arbitrary absolute URLs. Limit Plex paths to image prefixes, never forward tokens to external hosts, and only pass through image responses.

- **integrations:** Align Seerr statuses and Trakt auth with current APIs ([`f8fe1e8`](https://github.com/jovalle/watchtower/commit/f8fe1e838fdf31e60c4299345339680a28917384))

  Blocklisted Seerr titles no longer offer a request; deleted titles can be requested again. Trakt OAuth calls use auth.trakt.tv, send a versioned User-Agent, and share one refresh per user because refresh tokens are single-use. Movie scrobbles include title and year, and episodes without a TVDB ID fall back to show IDs with season and episode numbers.

- **player:** Scope playback to owned sessions and harden the stream proxies ([`15c5c67`](https://github.com/jovalle/watchtower/commit/15c5c677cffeaffaf9f6f8a824a7052c24b3c97c))

  Timeline writes are serialized per session and ordered across replacement sessions; HLS and stream proxies follow redirected playlists and honor Range and cancellation. Also adds the autoplay preference and the native receiver picker.

- **trakt:** Read the watchlist client ID from Integrations ([`47cfe27`](https://github.com/jovalle/watchtower/commit/47cfe2778d2bedb12305bb32ac3a6491d5f147f6))

  The Trakt watchlist import now uses the client ID saved in Settings > Integrations, falling back to TRAKT_CLIENT_ID.

### ♻️ Refactoring

- **trakt:** Remove the TRAKT_CLIENT_ID environment fallback ([`8a12e55`](https://github.com/jovalle/watchtower/commit/8a12e5568163ba4dd8429d7bebc9484697a01e61))

### 📚 Documentation

- Add the delivery plan, playback evaluation and implementation handoff ([`3868ec9`](https://github.com/jovalle/watchtower/commit/3868ec919091798d0ecf3e97f44ca61925c5c119))

<details>
<summary><strong>🔧 Maintenance</strong> (4)</summary>

- **deps:** Update actions/checkout action to v6 ([`a224600`](https://github.com/jovalle/watchtower/commit/a2246001602dbe0ba4140f28a3a47b044db6d92c)) by @renovate[bot]
- **deps:** Update actions/setup-node action to v6 ([`d480d4c`](https://github.com/jovalle/watchtower/commit/d480d4c79472afc13dfae2237716cfb962cc8fd1)) by @renovate[bot]
- **deps:** Update dependency node to v24 ([`025a8d1`](https://github.com/jovalle/watchtower/commit/025a8d19f45142f6f6337c0e6ee1b5e15ac5d546)) by @renovate[bot]
- **deps:** Remove unused @tanstack/react-virtual ([`aae18cf`](https://github.com/jovalle/watchtower/commit/aae18cf9107b7a4a3e87bba56fb4a470e1631659))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.8.0
```

**Full Changelog**: [`v1.7.0...v1.8.0`](https://github.com/jovalle/watchtower/compare/v1.7.0...v1.8.0)

<sub>28 commits · 167 days since v1.7.0</sub>

## [1.7.0](https://github.com/jovalle/watchtower/compare/v1.6.0...v1.7.0) (2026-04-13)

### 🚀 Features

- **auth:** Enhance session management with redirect sanitization and meta tags ([`bab3876`](https://github.com/jovalle/watchtower/commit/bab3876f191e4440d404f734c2f26ea493d92bee))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.7.0
```

**Full Changelog**: [`v1.6.0...v1.7.0`](https://github.com/jovalle/watchtower/compare/v1.6.0...v1.7.0)

<sub>1 commit · 18 days since v1.6.0</sub>

## [1.6.0](https://github.com/jovalle/watchtower/compare/v1.5.0...v1.6.0) (2026-03-26)

### 🚀 Features

- **vote:** Implement private cinema (movie night ranked choice voting) dashboard ([`36676f0`](https://github.com/jovalle/watchtower/commit/36676f00df93758b0db2700bcc82daad735de182))

  feat(vote): create vote layout for authenticated and guest users

  fix(server): silently reject Chrome DevTools well-known probes

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.6.0
```

**Full Changelog**: [`v1.5.0...v1.6.0`](https://github.com/jovalle/watchtower/compare/v1.5.0...v1.6.0)

<sub>1 commit · 78 days since v1.5.0</sub>

## [1.5.0](https://github.com/jovalle/watchtower/compare/v1.4.0...v1.5.0) (2026-01-07)

### 🚀 Features

- **images:** Add server-side resizing for poster and backdrop images ([`49ad481`](https://github.com/jovalle/watchtower/commit/49ad481ba08a6bb76d25019a62392eea387a64db))

### ⚡ Performance

- **watchlist:** Implement deferred loading ([`aa93937`](https://github.com/jovalle/watchtower/commit/aa939379671c912a43572b7367fff7c7c06fdc40))

<details>
<summary><strong>🔧 Maintenance</strong> (1)</summary>

- Add .serena to gitignore and update default client ID ([`ef4b645`](https://github.com/jovalle/watchtower/commit/ef4b645c1a0a75578dfae007f7ab7464e8856ed0))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.5.0
```

**Full Changelog**: [`v1.4.0...v1.5.0`](https://github.com/jovalle/watchtower/compare/v1.4.0...v1.5.0)

<sub>3 commits · 1 day since v1.4.0</sub>

## [1.4.0](https://github.com/jovalle/watchtower/compare/v1.3.0...v1.4.0) (2026-01-06)

### 🚀 Features

- **images:** Add server-side image caching ([`63c0139`](https://github.com/jovalle/watchtower/commit/63c013992dee26cb44e72b813472cb2928def95a))
- **player:** Improve HLS/transcode stream handling ([`c05d1a8`](https://github.com/jovalle/watchtower/commit/c05d1a847d0408aa7ac557be84286f2e524a3cc6))
- **server:** Add custom Express server with structured logging ([`ab8fa12`](https://github.com/jovalle/watchtower/commit/ab8fa1296312fee4298f1de2dde1ff37bda5ff77))
- **streaming:** Add HLS proxy for transcoded video streams ([`bc83d4f`](https://github.com/jovalle/watchtower/commit/bc83d4f3277d8a2fd1b3f337a4c6527194ad30cb))

### 🐛 Bug Fixes

- **server:** Resolve ESLint warning for dynamic import ([`51700e1`](https://github.com/jovalle/watchtower/commit/51700e175d3879f70844bf9b79d51b59142bb82b))

### ♻️ Refactoring

- **ui:** Improve MediaRow scroll for touch devices ([`31237c5`](https://github.com/jovalle/watchtower/commit/31237c5397f160e40c613589d4ea57470307468b))

### 📚 Documentation

- Convert roadmap to checkbox format ([`ffe2b68`](https://github.com/jovalle/watchtower/commit/ffe2b68ffca0e7411e82ffa7678df074deecdb6e))

<details>
<summary><strong>🔧 Maintenance</strong> (2)</summary>

- **build:** Add lockfile sync target ([`e6566ba`](https://github.com/jovalle/watchtower/commit/e6566ba58c66fafd4482501ecad9a0a78de2c9c5))
- **deps:** Add express, lru-cache, react-virtual and sync lockfiles ([`945cd24`](https://github.com/jovalle/watchtower/commit/945cd24bc06bae2ef01d6b2bab47a62b89638946))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.4.0
```

**Full Changelog**: [`v1.3.0...v1.4.0`](https://github.com/jovalle/watchtower/compare/v1.3.0...v1.4.0)

<sub>9 commits · 1 day since v1.3.0</sub>

## [1.3.0](https://github.com/jovalle/watchtower/compare/v1.2.1...v1.3.0) (2026-01-05)

### 🚀 Features

- **auth:** Add server access verification for shared users ([`f634ce7`](https://github.com/jovalle/watchtower/commit/f634ce7a66b3452b6a4cc749467d35d4e75b9793))
- **cache:** Add cache clearing endpoint for server owners ([`ea7dbc7`](https://github.com/jovalle/watchtower/commit/ea7dbc707e632977006771a5454612ba115238c3))
- **ratings:** Add OMDb integration for external ratings display ([`f8c3f5a`](https://github.com/jovalle/watchtower/commit/f8c3f5a3d72b9b46f6c60a27ba624018ac2bad92))
- **settings:** Add per-user watchlist configuration ([`963a8e8`](https://github.com/jovalle/watchtower/commit/963a8e84bc74c38db4d2fdd0226e773170b3b384))
- **watchlist:** Integrate per-user settings for trakt/imdb sources ([`0c478d0`](https://github.com/jovalle/watchtower/commit/0c478d0be020166b98f5eb120fa5dae482eef748))

### 🐛 Bug Fixes

- **mobile:** Prevent white bar artifacts with proper backgrounds and safe-area insets ([`08cf0c0`](https://github.com/jovalle/watchtower/commit/08cf0c08fda3d2354309ab46474787cf2f1c7869))
- **ui:** Update components for new auth context ([`73bac53`](https://github.com/jovalle/watchtower/commit/73bac53aac51b45ece3c3dc0a10748833834d5aa))
- Isolate user-specific cache data to prevent cross-user data leakage ([`d6d738a`](https://github.com/jovalle/watchtower/commit/d6d738a1f8748710f5e47c91268f6ee287132c4f))

### ♻️ Refactoring

- **api:** Migrate plex routes to use server-specific tokens ([`5fe1c53`](https://github.com/jovalle/watchtower/commit/5fe1c53dfa2d5973e191df45d13bb5de0deeab36))
- **config:** Simplify env vars and add per-user settings migration ([`52b4e77`](https://github.com/jovalle/watchtower/commit/52b4e7723d67396766dc42d109897cbc192506e9))
- **plex:** Clean up client and add type definitions ([`3bddced`](https://github.com/jovalle/watchtower/commit/3bddced929db6f9912a2ab09da551384b198d063))
- **routes:** Update app routes for new auth system ([`b8ecda4`](https://github.com/jovalle/watchtower/commit/b8ecda48e5e4eb4519c77b4ed14dc38b027b2ce4))

<details>
<summary><strong>🔧 Maintenance</strong> (1)</summary>

- Add linting configs and update gitignore ([`52f4b4e`](https://github.com/jovalle/watchtower/commit/52f4b4e843a791de171267755e5110b2a4bc8304))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.3.0
```

**Full Changelog**: [`v1.2.1...v1.3.0`](https://github.com/jovalle/watchtower/compare/v1.2.1...v1.3.0)

<sub>13 commits · 3 days since v1.2.1</sub>

## [1.2.1](https://github.com/jovalle/watchtower/compare/v1.2.0...v1.2.1) (2026-01-02)

### 🐛 Bug Fixes

- Proxy absolute image URLs to prevent mixed content errors ([`9f43d3a`](https://github.com/jovalle/watchtower/commit/9f43d3a05d328d9c6f53ab9f04df02de2f2afa3c))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.2.1
```

**Full Changelog**: [`v1.2.0...v1.2.1`](https://github.com/jovalle/watchtower/compare/v1.2.0...v1.2.1)

<sub>1 commit</sub>

## [1.2.0](https://github.com/jovalle/watchtower/compare/v1.1.0...v1.2.0) (2026-01-02)

### 🚀 Features

- **dashboard:** Add real-time streaming sessions dashboard ([`ad5e618`](https://github.com/jovalle/watchtower/commit/ad5e61812a56237964aca558e89734fac47bb839))
- **library:** Add macOS dock-style magnification to alphabet sidebar ([`f37723f`](https://github.com/jovalle/watchtower/commit/f37723f5753641546d004a44febc6780765d1f96))
- **plex:** Add streaming session types and API client methods ([`f7c0910`](https://github.com/jovalle/watchtower/commit/f7c0910bcc50f5b0f07d09104338bb6f26358bd8))
- **pwa:** Add progressive web app support with install prompt ([`0550301`](https://github.com/jovalle/watchtower/commit/0550301ef8b882e071bea2bdb9e2643ababdd663))
- **ui:** Add FilterDropdown multi-select component ([`1db9f18`](https://github.com/jovalle/watchtower/commit/1db9f18f2bf9a1986384ebe853b5462f56c7d645))

### 🐛 Bug Fixes

- **player:** Use named imports from hls.js to resolve lint warnings ([`d7a8d4d`](https://github.com/jovalle/watchtower/commit/d7a8d4dcefe5da6ceec8237cc32847df7cc09a78))
- **ui:** Minor tweaks to header, library, and media components ([`c59ac06`](https://github.com/jovalle/watchtower/commit/c59ac0671efe60379d16c28c62023d079f9e9283))
- **ui:** Improve ProxiedImage empty src handling and cache detection ([`3a9d329`](https://github.com/jovalle/watchtower/commit/3a9d32966bcac84ce1b92b7ff5f0028e2cf4a5a2))

### ♻️ Refactoring

- **media:** Reorganize media detail and watchlist pages ([`5f17298`](https://github.com/jovalle/watchtower/commit/5f17298512b669f705a4e9c49fbff18bd1d5be05))

<details>
<summary><strong>🔧 Maintenance</strong> (2)</summary>

- **docker:** Harden container security and update env config ([`8f9715a`](https://github.com/jovalle/watchtower/commit/8f9715ab0a0a11232bf15491903d54992dc5526f))
- Add frozen lockfile check and ci target ([`7ee7959`](https://github.com/jovalle/watchtower/commit/7ee7959c0281edf36f4f9853b732c3ba7054bbd4))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.2.0
```

**Full Changelog**: [`v1.1.0...v1.2.0`](https://github.com/jovalle/watchtower/compare/v1.1.0...v1.2.0)

<sub>11 commits · 1 day since v1.1.0</sub>

## [1.1.0](https://github.com/jovalle/watchtower/compare/v1.0.2...v1.1.0) (2026-01-01)

### 🚀 Features

- **docker:** Default PLEX_SERVER_URL to http://plex:32400 ([`e811c60`](https://github.com/jovalle/watchtower/commit/e811c60da07b624d5ca96ce1d07aebe2fb52028d))
- Add Plex image proxy API and ProxiedImage component ([`bbc6b5c`](https://github.com/jovalle/watchtower/commit/bbc6b5c3bf601748207bd7ba7f9f2464aa754a6c))
- Add startup health checks and Plex connectivity logging ([`04abb94`](https://github.com/jovalle/watchtower/commit/04abb9488b0a69236f0361e1784248eb5c85467d))

### ♻️ Refactoring

- **auth:** Remove login page, redirect directly to Plex OAuth ([`eec1ea4`](https://github.com/jovalle/watchtower/commit/eec1ea4b2a692c07b4197006b22e4829df61714b))
- **media:** Replace img tags with ProxiedImage component ([`e2a10a2`](https://github.com/jovalle/watchtower/commit/e2a10a2ffa0c976cc5b045b0fa5c0ac09970a62c))
- **routes:** Use shared image proxy helpers across all routes ([`0bc9ffa`](https://github.com/jovalle/watchtower/commit/0bc9ffaa7ee5d69b3ad457c85d9a25352413ded6))

### 📚 Documentation

- Generating favicons ([`91cfef0`](https://github.com/jovalle/watchtower/commit/91cfef09e913ea5e312c8685d163862ae2ffec31))

<details>
<summary><strong>🔧 Maintenance</strong> (8)</summary>

- Update favicon assets ([`091d943`](https://github.com/jovalle/watchtower/commit/091d9438970fa5d92f741739e337ad9b41de67c9))
- **release:** Switch from exec to npm plugin for version bumping ([`c7a92d2`](https://github.com/jovalle/watchtower/commit/c7a92d2f28c7aaa12a83ee41f8622c0eb1072654))
- Add Makefile with dev, build, test, and docker targets ([`7d1a670`](https://github.com/jovalle/watchtower/commit/7d1a670534eb2be7e1dc300362587cdd8f582cb1))
- Make lint ([`7641053`](https://github.com/jovalle/watchtower/commit/7641053c926a85d32348c55b5d0bc1a7b0c6b41a))
- Ensure lint-free to commit ([`82b0c90`](https://github.com/jovalle/watchtower/commit/82b0c90a816a4c33a1114e6fec24fbf1b5750c67))
- Trigger release on successful builds ([`a2661b5`](https://github.com/jovalle/watchtower/commit/a2661b5a3e09b5eeedeba16859dad2288c4dc18d))
- **docker:** Skip lifecycle scripts in prod install to avoid missing husky ([`799092e`](https://github.com/jovalle/watchtower/commit/799092e9226fb3c20133bbac6f0f731e6dde84f8))
- **release:** Create .release-version file for docker publish trigger ([`ea2c7ab`](https://github.com/jovalle/watchtower/commit/ea2c7ab9bc663f881e19f047db1314b25144a26f))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.1.0
```

**Full Changelog**: [`v1.0.2...v1.1.0`](https://github.com/jovalle/watchtower/compare/v1.0.2...v1.1.0)

<sub>15 commits · 1 day since v1.0.2</sub>

## [1.0.2](https://github.com/jovalle/watchtower/compare/v1.0.1...v1.0.2) (2025-12-31)

### 🐛 Bug Fixes

- Set lighter mango for hover (used dittotones to generate palette) ([`88137e1`](https://github.com/jovalle/watchtower/commit/88137e14005f96cf79522788fb94003b838db13b))
- Docker compose build/up ([`6c06295`](https://github.com/jovalle/watchtower/commit/6c062951fb919cd38cec9c0fbfdaa74c11c2534c))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.0.2
```

**Full Changelog**: [`v1.0.1...v1.0.2`](https://github.com/jovalle/watchtower/compare/v1.0.1...v1.0.2)

<sub>2 commits · 2 days since v1.0.1</sub>

## [1.0.1](https://github.com/jovalle/watchtower/compare/v1.0.0...v1.0.1) (2025-12-29)

### 🐛 Bug Fixes

- Enable git credentials for semantic-release ([`6014f61`](https://github.com/jovalle/watchtower/commit/6014f6196e0ccdcf65cb1118296a520547a7649b))

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.0.1
```

**Full Changelog**: [`v1.0.0...v1.0.1`](https://github.com/jovalle/watchtower/compare/v1.0.0...v1.0.1)

<sub>1 commit</sub>

## [1.0.0](https://github.com/jovalle/watchtower/releases/tag/v1.0.0) (2025-12-29)

### ♻️ Refactoring

- First release ([`8e706a5`](https://github.com/jovalle/watchtower/commit/8e706a58eead5a163b4281f3d2c1d23ae31990ae))

<details>
<summary><strong>🔧 Maintenance</strong> (1)</summary>

- Add README ([`ba2e5b4`](https://github.com/jovalle/watchtower/commit/ba2e5b4b182130c39fd92e5f2de9059dcb297b70))

</details>

### 🐳 Upgrade

```sh
docker pull ghcr.io/jovalle/watchtower:1.0.0
```

<sub>2 commits</sub>

