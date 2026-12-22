# Experimental KosmicKrisp Driver Patch Set (`asvo`)

- **Upstream Repository**: `https://gitlab.freedesktop.org/mesa/mesa`
- **Base Mesa `main` Commit**: `5c23a0a` (`2026-12-06`, includes barrier rework `2768560f`, constant address space `39f9d1f8`, Metal OOM fix `0db4e290`, and `!46829` Commit 1/2)
- **License**: MIT (Mesa 3D)
- **Attribution Rule**: Every patch file in `patches/` retains full upstream `Author`, `Date`, `Upstream-MR`, `Upstream-ID`, `Upstream-Title`, `Upstream-Author`, and `License: MIT (Mesa 3D)` headers.

| Order | Patch File | Upstream MR | Author | Status | Summary |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 0001 | `0001-mr46515-stitch-render-passes.patch` | [`!46515`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46515) | Pol Epié | **Skipped (needs rebase)** | Consecutive load/store render pass stitching; conflicts with upstream `2768560f` (`kk: Rework barriers`) across `mtl_encoder.m`, `kk_cmd_buffer.c`, `kk_cmd_draw.c`, and `kk_event.c`. |
| 0002 | `0002-mr46404-fast-divide.patch` | [`!46404`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46404) | Sercan Firat | **Applied** (`06ea242`) | Emit 32-bit `fdiv` as `fast::divide` in Metal shader translation. |
| 0003 | `0003-mr46402-lower-fpow.patch` | [`!46402`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46402) | Sercan Firat | **Applied** (`13ab4c9`) | Lower `fpow` to `exp2(log2(a) * b)` before MSL emission. |
| 0004 | `0004-mr46361-indirect-draw-icb.patch` | [`!46361`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46361) | Sercan Firat | **Applied** (`7339397`, `d39a41a`) | Fold single-sample fragment ID/pos and encode indirect count draws into Metal ICB inside render pass. |
| 0005 | `0005-mr46829-vectorize-fs-outputs.patch` | [`!46829`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46829) | Sakaax (`@Sakaax`) | **Applied** (`c92a778`) | Commit 2/2 (`kk_shader.c`): scalarize, CSE, and vectorize fragment shader outputs before `nir_lower_blend` (Commit 1/2 is already in `5c23a0a`). |
| 0006 | `0006-mr46989-metal-wireframe.patch` | [`!46989`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46989) | Nilton Perim Neto | **Applied** (`ef12dda`, `11bd4dd`, `0ecd886`) | Support `VK_POLYGON_MODE_LINE` with Metal wireframe (`fillModeNonSolid`), eliminating RenderPearl wireframe pipeline errors. |
| 0007 | `0007-asvo-metalfx-spatial.patch` | Adapted from [`!46529`](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/46529) | Sercan Firat (`@nivogli`), adapted by ASVO | **Applied** (`6207938`) | Strips temporal inputs from `!46529` (`c68f57f5`) to add opt-in `MTL4FXSpatialScaler` spatial upscaling (`KK_MFX_SPATIAL_LAYOUT`, `MESA_KK_MFX=1`). |
