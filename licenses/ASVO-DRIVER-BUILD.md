# Prebuilt macOS `arm64` KosmicKrisp Driver Binaries

## Why Prebuilt Binaries Are Included Here

GitHub Actions cloud runners currently do not ship **macOS 26+ / Metal 4 SDK** headers (`MTL4FXSpatialScaler`, Metal 4 Vulkan lowering), so `libvulkan_kosmickrisp.dylib` cannot be compiled from source on hosted CI runners.

Including the reproducible `arm64` binaries here lets GitHub Actions build full-featured **ASVO (`1.0.0+`)** JARs embedding KosmicKrisp + MetalFX Spatial, while local Apple Silicon developers can either reuse these files or overwrite `cache/kosmickrisp-exp/libvulkan_kosmickrisp.dylib` from a local Mesa build.

---

## Source Provenance & Licenses

| Binary | Size | Upstream Source & Version | License |
| :--- | :--- | :--- | :--- |
| `libvulkan_kosmickrisp.dylib` | ~9.0 MB | [Mesa 3D](https://gitlab.freedesktop.org/mesa/mesa) base commit [`5c23a0a`](https://gitlab.freedesktop.org/mesa/mesa/-/commit/5c23a0a) + ASVO patch set `0002`–`0007` (see [../../PATCHES.md](../../PATCHES.md)) | **MIT** |
| `libvulkan.1.dylib` | ~1.5 MB | [KhronosGroup/Vulkan-Loader](https://github.com/KhronosGroup/Vulkan-Loader) from LunarG Vulkan SDK `1.4.363` (macOS `arm64`) | **Apache-2.0** |

Full third-party attributions are bundled in [../../../../THIRD_PARTY_NOTICES.md](../../../../THIRD_PARTY_NOTICES.md).

---

## Reproducible Build Commands (Apple Silicon macOS 26+)

Prerequisites: Xcode Command Line Tools (macOS 26+ SDK), `meson` (`>= 1.12`), `ninja`, `llvm` / `spirv-tools` (e.g. Homebrew `llvm`, `meson`, `ninja`, `pkgconf`, `glslang`, `spirv-llvm-translator`), Python `mako` & `pyyaml`.

```bash
# 1. Clone Mesa 3D at the exact tested base commit
git clone https://gitlab.freedesktop.org/mesa/mesa.git mesa-src
cd mesa-src
git checkout 5c23a0a

# 2. Apply ASVO's cited MR patch set (0002-0006 upstream MRs + 0007 MetalFX Spatial)
git am /path/to/Apple-Silicon-VK-Optimization/native/kosmickrisp/patches/000[2-7]-*.patch
cd ..

# 3. Configure KosmicKrisp Vulkan-only release build (LTO disabled per Mesa upstream guard)
meson setup mesa-build mesa-src \
  -Dbuildtype=release \
  -Dplatforms=macos \
  -Dvulkan-drivers=kosmickrisp \
  -Dgallium-drivers= \
  -Dopengl=false \
  -Dzstd=disabled \
  -Dshared-llvm=enabled \
  -Dstrip=true \
  -Dprefer_static=true

# 4. Build the KosmicKrisp Vulkan ICD (~9.0 MB)
ninja -C mesa-build src/kosmickrisp/vulkan/libvulkan_kosmickrisp.dylib
```

> Note: Patch `0001-mr46515-stitch-render-passes.patch` is intentionally archived as **skipped** in `PATCHES.md` because Mesa commit `2768560f` (`kk: Rework barriers`) rewrote barrier encoding and ASVO handles safe RenderPass stitching in Java (`VulkanCommandEncoderMixin`).

---

## SHA-256 Checksums

```text
0bcd62c6b3bcba4ef7c82344da3eb058892bb00b56b75ac6a6e7c8765a208c85  libvulkan.1.dylib
1ae63b469bf7d4b1c508a2f7337477829092065b2a721783b5b7d6848051e293  libvulkan_kosmickrisp.dylib
```
