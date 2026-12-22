# KosmicKrisp Forcer

面向 **Minecraft Java Edition 26.4 + Fabric** 的客户端模组，在 **Apple Silicon + macOS 26+** 上：

1. **自动切换驱动**：把 LWJGL 的 Vulkan 绑定切换到模组内置的 **Mesa KosmicKrisp**（Vulkan-on-Metal）驱动——通过 Java 25 FFM `setenv` 设置 `VK_DRIVER_FILES` 并重绑 `org.lwjgl.vulkan.libname`，无需任何启动参数；
2. **Apple Silicon 渲染优化**：移植自 [Apple-Silicon-VK-Optimization (ASVO)](https://github.com/Dracen-W/Apple-Silicon-VK-Optimization)（MIT）的整套 RenderPearl/Vulkan 优化——UMA 零拷贝、TBDR RenderPass 缝合、SPIR-V FP16 着色器、持久化管线缓存、MetalFX/CAS 空间超分 + 动态分辨率（DRS），以及 Iris 阴影缩放与 Sodium 视频设置页。

## 环境要求

| 项目 | 要求 |
| --- | --- |
| 游戏 | Minecraft Java Edition **26.4**（Fabric） |
| 加载器 | Fabric Loader **≥ 0.20.0** |
| Java | **25+**，并允许 FFM 原生访问（官方启动参数已带 `--enable-native-access=ALL-UNNAMED`） |
| 系统 | **macOS 26+**，**Apple Silicon（arm64）** |
| 图形 API | 默认或 Vulkan（`options.txt` 中 `preferredGraphicsBackend:"default"` 或 `"vulkan"`） |
| 推荐 | **Sodium ≥ 0.9.4**（视频设置页）、**Iris ≥ 1.12.3**（阴影缩放，二者均为软依赖） |

Sodium/Iris 都是**可选**的：没有 Sodium 时设置页不出现，没有 Iris 时相关 mixin 自动跳过，核心功能不受影响。

## 安装

1. 安装 Fabric Loader 0.20.0 或更高版本。
2. 将 `kosmickrisp-forcer-1.1.1+mc26.4-fabric.jar` 放进 `.minecraft/mods/`。
3. 确认 `options.txt` 中图形 API 不是 `"opengl"`。
4. 启动游戏。首次启动会释放原生驱动到
   `.minecraft/cache/kosmickrisp-forcer/driver/mesa-kosmickrisp-1.4.368-5c23a0a-arm64/`，
   并生成配置文件 `config/asvo.properties`。

启动成功时 `latest.log` 中应看到（实测输出）：

```text
[KosmicKrisp Forcer] Using bundled Mesa KosmicKrisp through the Vulkan loader at .../libvulkan.1.dylib (ICD: .../kosmickrisp_icd.json).
    VK_DRIVER_FILES was set with Java 25 FFM setenv; org.lwjgl.vulkan.libname was rebound from '<unset>' to ...
[ASVO] Bundled KosmicKrisp already staged by the pre-launch bootstrap; armed MetalFX Spatial (MESA_KK_MFX=1), loader=...
[ASVO] Initialized (Fabric 26.4) on ... | active=true (pipelineCache=true, umaZeroCopy=true, tbdrMemoryless=true, fp16Shaders=true, renderScale=0.75, upscaler=auto)
[ASVO] VkPipelineCache ready for [Apple M5 Pro] (Vulkan 1.4.368, ...)
[ASVO] ASVO shader FP16 capability: VK12 shaderFloat16=true (mode=OpCapability Float16 / half)
(Minecraft) Using graphics backend Vulkan, using drivers: 1.4.368 KosmicKrisp Mesa 27.0.0-devel (git-6207938d45)
(Iris) GPU: Apple M5 Pro (Vulkan 1.4.368 KosmicKrisp Mesa 27.0.0-devel (git-6207938d45))
```

进入世界并退出时会打印优化统计（实测）：

```text
[ASVO] 3D Spatial Upscaler active: 1196x672 -> 1708x960 (scale=0.7, pixels=-51%, mode=metalfx-spatial)
[ASVO] DRS adjusted 3D render scale: 70% -> 80% (ema=8.4 ms, target=16.7 ms)
[ASVO] UMA summary: zeroCopyBuffers=66 (3818 KB staged-eliminated), narrowedWriteBarriers=22108, coalescedWriteBarriers=10338
[ASVO] TBDR summary: ... stitchedRenderPasses=9863, stitchAliasingBreaks=0, redirectedBufferWrites=0
[ASVO] Shader FP16 summary: inspected=478, optimizedFragment=239, ... prunedIsolated=2219, ...
```

## 优化特性

| 特性 | 说明 | 主要实现 |
| --- | --- | --- |
| UMA 零拷贝 | 初次写入直接落到 `DEVICE_LOCAL\|HOST_VISIBLE\|HOST_COHERENT`（Metal Shared）缓冲，免除 CPU→GPU staging 拷贝；合并连续写入的屏障 | `VulkanDeviceMixin`、`VulkanGpuBufferDirectMixin`、`VulkanCommandEncoderMixin`、`AsvoUmaContext` |
| TBDR RenderPass 缝合 | 相容的连续 RenderPass 合并执行（26.4 的传统 `VkRenderPass` 路径已适配），避免 Tile Memory 反复刷回内存；窄化 `ALL_COMMANDS` 屏障 | `VulkanRenderPassMixin`、`VulkanCommandEncoderMixin`、`AsvoTbdrContext` |
| SPIR-V FP16 | 安全的片段算术链降为原生 `half`，收益不足的孤岛剪枝；HDR/UV/深度/导数保持 FP32 | `SpirvFp16Rewriter`、`VulkanRenderPipelineMixin`、`VulkanFeatureSetsMixin` |
| 管线缓存 | `VkPipelineCache` 持久化；26.4 若已有外部缓存则自动让位（避免重复） | `AsvoPipelineCache`、`VulkanRenderPipelineMixin`、`VulkanDeviceMixin` |
| MetalFX / CAS 超分 + DRS | 3D 场景按 30%–100% 缩放渲染，HUD/UI 保持原生清晰；驱动内置 `MTL4FXSpatialScaler` 优先，自动回退 CAS；动态分辨率按帧时间自动调节 | `GameRendererUpscaleMixin`、`AsvoUpscaler`、`AsvoDynamicResolution`、`VulkanCommandEncoderMixin` |
| Iris 阴影缩放 | `shadow_scale` 50%–100% 缩小阴影图（需要 Iris，mixin 自动门控） | `IrisRenderTargetsMixin` 等3个 mixin |
| Sodium 设置页 | 视频设置中直接调节超分/DRS/FP16/UMA/TBDR/管线缓存等选项（需要 Sodium） | `AsvoSodiumConfigEntryPoint` |

## 配置

`config/asvo.properties`（首次启动自动生成；也可在 Sodium 视频设置页中修改并保存）：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 优化功能总开关（不影响驱动切换） |
| `use_bundled_kosmickrisp` | `true` | 是否激活内置 KosmicKrisp 驱动（`false` 时本模组与 ASVO 引导都不切换驱动） |
| `upscaler` | `auto` | `auto`（MetalFX 优先）/ `metalfx` / `cas` / `linear` |
| `render_scale` | `0.75` | 3D 渲染缩放（0.30–1.00） |
| `dynamic_resolution` | `true` | 动态分辨率（按帧时间自动调 `render_scale`） |
| `drs_target_fps` | `60` | DRS 目标帧率（30–120） |
| `shadow_scale` | `0.75` | Iris 阴影图缩放（0.50–1.00，需 Iris） |
| `cas_sharpness` | `0.65` | CAS 锐化强度 |
| `pipeline_cache` / `uma_zero_copy` / `tbdr_memoryless` / `render_pass_stitch` / `fp16_shaders` | `true` | 各优化项独立开关 |
| `metal_hud` | `false` | Metal Performance HUD（`MTL_HUD_ENABLED`） |
| `vulkan_loader` / `vk_driver_files` | 空 | 自定义 Loader / ICD 路径（设置后走 ASVO 自定义路径逻辑） |

系统属性优先级高于配置文件，如 `-Dasvo.render_scale=0.5`、`-Dasvo.upscaler=cas`。

命令行开关：

| 目的 | 设置 |
| --- | --- |
| 禁用驱动切换 | `-Dkosmickrisp-forcer.disable=true` 或环境变量 `KOSMICKRISP_FORCER_DISABLE=1` |
| 强制覆盖已有 `VK_DRIVER_FILES` | `-Dkosmickrisp-forcer.force=true` |

## 工作原理

**驱动切换**（`dev.kosmickrisp.forcer`，Fabric `preLaunch`，早于 `Main.main`）：

1. 加载共享配置 `config/asvo.properties`（与后续 client 入口读取同一份）；
2. 校验 Apple Silicon + macOS 26+，并尊重已有的 `VK_DRIVER_FILES`/`VK_ICD_FILENAMES`（除非 `force`）；
3. 从 JAR 释放 `libvulkan.1.dylib`（Khronos Loader）与 `libvulkan_kosmickrisp.dylib`（Mesa ICD），按大小 + SHA-256 校验；
4. 写 ICD 清单，通过 **Java 25 FFM（`java.lang.foreign`）** 调 libc `setenv` 设置 `VK_DRIVER_FILES`（及旧名 `VK_ICD_FILENAMES`、`MESA_SHADER_CACHE_DIR`）——Java 的 `System.getenv()` 是只读快照，必须用原生 `setenv`；
5. 设置 `org.lwjgl.vulkan.libname` 为内置 Loader，随后 Minecraft 自己的 `NativeLibrariesBootstrap.tryLoadingVulkan()` → `VK.create()` 会打开内置 Loader，Loader 再按 `VK_DRIVER_FILES` 加载 KosmicKrisp。

**优化引导**（`io.github.dracenw.asvo`，Fabric `client` 入口，位于 `Minecraft.<init>` 早期）：`AsvoMod.init` → `AsvoDriverBootstrap` 检测到 preLaunch 已完成 staging（`org.lwjgl.vulkan.libname` 已设置），跳过重复释放，仅补设 `MESA_KK_MFX=1`（MetalFX 通道，需在 ICD 加载前生效）并记录活动 Loader 路径。12 个 mixin 随目标类加载时应用，其中 Iris 相关3个由 `AsvoMixinPlugin` 按 Iris 是否存在自动门控。

**26.4 适配要点**：ASVO 原版针对 26.3 的 dynamic rendering（`vkCmdBegin/EndRenderingKHR`），26.4 已改回传统 `VkRenderPass`（`vkCmdBegin/EndRenderPass2` + Framebuffer）。本移植重写了缝合的 begin/redirect、强制结束与 ALIASING 重开路径，并按 `RenderPassLayout` 附件顺序重建 LOAD/STORE 变体的 RenderPass；CAS 顶点着色器由已移除的 `core/screenquad` 换为 `core/screentriangle`。

**26.4.1 后期效果路径（1.1.1 修复）**：当存在已应用的后期效果（如 `minecraft:end_of_frame`）时，`render3dHud` 会用**原生窗口尺寸**的 `hud3DTarget` 深度搭配 `mainRenderTarget` 颜色——本模组替换主目标后二者尺寸不一致，触发 `All texture views must be the same size to start a RenderPass` 崩溃（`renderItemInHand`）。1.1.1 起，缩放激活时 `hud3DTarget` 会随主目标一起被替换为同比例的深度目标，并在帧首中断恢复、超分结束、窗口关闭三个还原点同步还原。完整诊断与复现见 [`VERIFICATION.md`](VERIFICATION.md) 第 4 节。

## 内置版本

| 组件 | 版本 / 来源 | 许可 |
| --- | --- | --- |
| Mesa KosmicKrisp | Mesa `main` `5c23a0a`，Vulkan 1.4.368，含 ASVO `0002`–`0007` 补丁（含 MetalFX Spatial） | MIT |
| Vulkan Loader | Khronos Vulkan-Loader，LunarG Vulkan SDK 1.4.363.1（arm64） | Apache-2.0 |
| 优化代码 | 移植自 Apple-Silicon-VK-Optimization (ASVO) 1.0.0，适配 MC 26.4 | MIT |

补丁列表、来源与校验和见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 与 JAR 内 `META-INF/licenses/`。

## 从源码构建

```bash
./gradlew build
```

产物：`build/libs/kosmickrisp-forcer-1.1.1+mc26.4-fabric.jar`。需要 JDK 25+（`--release 25`，已在 JDK 27 上构建）。`./gradlew runClient` 会带上 Sodium 0.9.4、Iris 1.12.4 与 Fabric API 作为开发运行环境。

## 验证

见 [`VERIFICATION.md`](VERIFICATION.md)：Java 25 + Minecraft 26.4 + Fabric Loader 0.20.1 + Sodium 0.9.4 + Iris 1.12.4 实机（Apple M5 Pro / macOS 27.2.1）测试，驱动、全部 mixin、MetalFX 超分、DRS、UMA/TBDR/FP16 统计均已确认；第 4 节记录了对真实崩溃日志的根因定位、确定性复现与修复验证。

## 已知边界

- 仅 Apple Silicon + macOS 26+；其他平台安全跳过驱动切换。
- 图形 API 设为 OpenGL 时不生效（本模组只影响 Vulkan 路径）。
- Sodium/Iris 为软依赖；Iris 未来版本若改动 `VulkanGraphicsPipeline`/`RenderTargets` 内部签名，对应 mixin 会拒绝应用（mixin `required=true` 会报错），届时请回退 Iris 版本。
- `VkPipelineCache` 在 26.4 检测到原版外部缓存时会让位（日志 `yielded to external cache`），属预期行为。
- 26.4 已无 `core/screenquad`，CAS 使用 `core/screentriangle`；若自定义资源包覆盖该着色器，超分自动回退 linear。
- 首次启动释放约 11 MB 原生文件。

## 许可与致谢

本模组代码以 MIT 许可发布（[`LICENSE`](LICENSE)）。优化功能的大量代码移植自 [Apple-Silicon-VK-Optimization (ASVO)](https://github.com/Dracen-W/Apple-Silicon-VK-Optimization)（Dracen-W，MIT），已随包附带其许可证与第三方声明；驱动来自 Mesa（MIT），Vulkan Loader 来自 KhronosGroup（Apache-2.0）。
