# Third-Party Notices

Apple Silicon VK Optimization (ASVO) optionally bundles prebuilt runtime binaries from the following open-source projects inside `META-INF/asvo-driver/macos-arm64/` to provide zero-configuration Vulkan 1.4 support on Apple Silicon (macOS 26+):

## 1. Mesa KosmicKrisp (`libvulkan_kosmickrisp.dylib`)
- **Project**: Mesa 3D Graphics Library — KosmicKrisp Vulkan-on-Metal driver (`gitlab.freedesktop.org/mesa/mesa`)
- **Source Build**: Upstream Mesa `main` commit `5c23a0a` (Vulkan `1.4.368`) with cited upstream MRs [`!46404`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46404), [`!46402`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46402), [`!46361`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46361), [`!46829`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46829), [`!46989`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46989), and `MTL4FXSpatialScaler` adaptation of [`!46529`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46529) (Sercan Firat / `@nivogli`, see `native/kosmickrisp/PATCHES.md`)
- **License**: MIT License (Mesa / LunarG / contributors)

## 2. Khronos Vulkan Loader (`libvulkan.1.dylib`)
- **Project**: KhronosGroup / Vulkan-Loader (`github.com/KhronosGroup/Vulkan-Loader`)
- **Source Distribution**: LunarG Vulkan SDK for macOS (`1.4.363.1`)
- **License**: Apache License 2.0
