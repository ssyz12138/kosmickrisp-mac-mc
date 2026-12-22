# Third-Party Notices

KosmicKrisp Forcer bundles the following third-party components.

## 1. Apple-Silicon-VK-Optimization (ASVO) — Java sources

A substantial portion of this mod's Java code is **derived from and adapted from**
[Apple-Silicon-VK-Optimization (ASVO)](https://github.com/Dracen-W/Apple-Silicon-VK-Optimization)
by Dracen-W, including:

- `io.github.dracenw.asvo.**` — driver bootstrap, configuration, mixins
  (UMA zero-copy, TBDR RenderPass stitching, SPIR-V FP16 rewriter, persistent
  VkPipelineCache, MetalFX/CAS upscaler + DRS, Iris integration), Sodium
  video-settings entry point, and supporting statistics/context classes;
- `assets/asvo/**` — language files, CAS fragment shader, icon;
- `asvo.mixins.json`.

Changes made for this mod: adaptation to Minecraft **26.4** (classic
`VkRenderPass` instead of dynamic rendering, `core/screentriangle` vertex
shader, `RenderPassDescriptor` flat-attachment API, `RenderPassLayout`-based
`createRenderPass`), integration with the pre-launch KosmicKrisp driver
bootstrap, and a pre-staged short-circuit in `AsvoDriverBootstrap`.

- **License:** MIT — full text: `META-INF/licenses/ASVO-LICENSE.txt`
- Upstream notices: `META-INF/licenses/ASVO-THIRD-PARTY-NOTICES.md`
- Driver patch provenance: `META-INF/licenses/ASVO-DRIVER-PATCHES.md`,
  `META-INF/licenses/ASVO-DRIVER-BUILD.md`

## 2. Mesa KosmicKrisp (`libvulkan_kosmickrisp.dylib`)

- **Project:** Mesa 3D Graphics Library, KosmicKrisp Vulkan-on-Metal driver
- **Upstream:** https://gitlab.freedesktop.org/mesa/mesa
- **Base commit:** Mesa `main` `5c23a0a` (Vulkan 1.4.368)
- **Build:** ASVO's prebuilt macOS arm64 driver (upstream MR patches + opt-in
  MetalFX Spatial patch, see `META-INF/licenses/ASVO-DRIVER-PATCHES.md`).
- **SHA-256:** `1ae63b469bf7d4b1c508a2f7337477829092065b2a721783b5b7d6848051e293`
- **License:** MIT (Mesa / contributors). Full text:
  `META-INF/licenses/MESA-LICENSE.rst`.

KosmicKrisp requires macOS 26+ and Apple Silicon (Metal 4). This mod only
activates it on such systems.

## 3. Khronos Vulkan Loader (`libvulkan.1.dylib`)

- **Project:** KhronosGroup / Vulkan-Loader
- **Source distribution:** LunarG Vulkan SDK 1.4.363.1, macOS universal binary
  (the bundled copy contains the arm64 slice)
- **SHA-256:** `0bcd62c6b3bcba4ef7c82344da3eb058892bb00b56b75ac6a6e7c8765a208c85`
- **License:** Apache License 2.0. Full text:
  `META-INF/licenses/VULKAN-LOADER-LICENSE.txt`.

## 4. Other files

- `META-INF/licenses/MESA-LICENSE.rst` is the generic Mesa license
  documentation; individual Mesa source files may carry other permissive
  licenses (see that document).
