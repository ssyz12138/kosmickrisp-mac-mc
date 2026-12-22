# 验证记录

> 版本说明：`1.1.0+mc26.4` 是在本记录验证过的 `1.0.0+mc26.4` 代码基础上
> 仅提升版本号的重新打包，代码与资源完全一致；下文第 1–3 节的实测日志均来自该代码。
> `1.1.1+mc26.4` 在 1.1.0 基础上修复了第 4 节的真实崩溃（`hud3DTarget` 尺寸不一致）。
> `1.0.0` 与 `1.1.0` 的全部交付物原样保留在 `dist/` 中。

机器：Apple M5 Pro（Mac17,16），arm64；系统：macOS 27.2.1（Darwin 27.2.0）。
游戏：Minecraft Java Edition 26.4 + Fabric Loader 0.20.1 + Sodium 0.9.4+mc26.4
+ Iris 1.12.4+mc26.4 + Fabric API 0.169.4+26.4。

## 1. 内置驱动直接验证（绕过游戏）

从最终 JAR 解出两个 dylib，用 Vulkan SDK `vulkaninfo --summary` 查询：

```text
apiVersion         = 1.4.368
deviceName         = Apple M5 Pro
driverID           = DRIVER_ID_MESA_KOSMICKRISP
driverName         = KosmicKrisp
driverInfo         = Mesa 27.0.0-devel (git-6207938d45)
```

两个 dylib 均通过 `codesign --verify`（ad-hoc、arm64）。

## 2. 打包 JAR 在 Java 25 上启动（生产类环境）

使用 **Java 25.0.5.1 LTS（Corretto）**、官方 26.4 库 + Fabric Loader，
只安装 `kosmickrisp-forcer-1.0.0+mc26.4-fabric.jar`：

```text
Loading 5 mods: fabricloader 0.20.1, java 25, kosmickrisp-forcer 1.0.0+mc26.4, minecraft 26.4
[KosmicKrisp Forcer] Using bundled Mesa KosmicKrisp through the Vulkan loader at .../libvulkan.1.dylib ...
    VK_DRIVER_FILES was set with Java 25 FFM setenv; org.lwjgl.vulkan.libname was rebound ...
(Minecraft) Using graphics backend Vulkan, using drivers: 1.4.368 KosmicKrisp Mesa 27.0.0-devel (git-6207938d45)
(Minecraft) Using graphics device: Apple M5 Pro (APPLE)
```

第二次启动复用已释放的 dylib（SHA-256 校验通过），仍为 KosmicKrisp。

## 3. 移植 ASVO 优化后的完整验证（`./gradlew runClient`）

2026-12-21，JDK 27（Loom 开发运行），Sodium + Iris + Fabric API 全量环境。
启动 → 进入世界渲染 → 正常退出（exit 0），关键日志：

```text
[KosmicKrisp Forcer] Using bundled Mesa KosmicKrisp ... (VK_DRIVER_FILES set with Java 25 FFM setenv)
[ASVO] Bundled KosmicKrisp already staged by the pre-launch bootstrap; armed MetalFX Spatial (MESA_KK_MFX=1)
[ASVO] Initialized (Fabric 26.4) ... active=true (pipelineCache=true, umaZeroCopy=true, tbdrMemoryless=true, fp16Shaders=true, renderScale=0.75, upscaler=auto)
[ASVO] VkPipelineCache ready for [Apple M5 Pro] (Vulkan 1.4.368, driverVersion=0x6863063)
[ASVO] ASVO shader FP16 capability: VK12 shaderFloat16=true (mode=OpCapability Float16 / half)
(Minecraft) Enabling optional FeatureSet [ASVO Shader Float16]        ← VulkanFeatureSetsMixin 生效
(Minecraft) Using graphics backend Vulkan, using drivers: 1.4.368 KosmicKrisp Mesa 27.0.0-devel (git-6207938d45)
(Iris) GPU: Apple M5 Pro (Vulkan 1.4.368 KosmicKrisp Mesa 27.0.0-devel ...)   ← Iris 识别驱动
[ASVO] 3D Spatial Upscaler active: 1196x672 -> 1708x960 (scale=0.7, pixels=-51%, mode=metalfx-spatial)
[ASVO] DRS adjusted 3D render scale: 70% -> 80% -> 90% -> 100% (ema=8.4 ms, target=16.7 ms)

退出时统计：
[ASVO] UMA summary: zeroCopyBuffers=66 (3818 KB staged-eliminated),
       narrowedWriteBarriers=22108, coalescedWriteBarriers=10338
[ASVO] TBDR summary: narrowedRenderPassBarriers=102552, narrowedTransferClearBarriers=138155,
       stitchedRenderPasses=9863, stitchAliasingBreaks=0, redirectedBufferWrites=0
[ASVO] Shader FP16 summary: inspected=478, optimizedFragment=239, prunedIsolated=2219, skipped=239
[ASVO] VkPipelineCache yielded to external cache (externalHits=239, asvoHits=0)
```

- **12 个 mixin 全部应用成功**，无 `Critical injection failure`；
- 日志中除离线测试账户的 Realms/401（与模组无关）外无 ERROR；
- `config/asvo.properties` 自动生成，全部默认键正确。

### 26.4 适配中修复的问题

| 问题 | 修复 |
| --- | --- |
| 26.4 用传统 `VkRenderPass` 取代 dynamic rendering，`vkCmdBeginRenderingKHR` 重定向目标消失（mixin 注入失败） | 缝合 begin 重定向改为 `VK12.vkCmdBeginRenderPass2`；强制结束改为 `vkCmdEndRenderPass2`；ALIASING/重开路径按 `RenderPassLayout` 附件顺序重建 LOAD/STORE 变体 RenderPass + Framebuffer |
| `RenderPassDescriptor` 改为扁平非泛型 `attachments()`，`colorAttachments()`/`depthAttachment()` 移除 | 按 `layout.attachmentFormats()` 的 `hasDepthAspect()` 逐索引区分颜色/深度附件 |
| `createRenderPass` 增加 `RenderPassLayout` 参数；`getCompiledPipelineNullable` 增加 subpass 参数 | 使用 `RenderPassLayouts.COLOR_ONLY` / `.subpass(0)` |
| `RenderPipeline`、`RenderPipelines` 类包移动 | 更新 import（`blaze3d.pipeline` / `client.renderer.pipeline`） |
| 26.4 移除 `core/screenquad`，CAS 顶点着色器找不到（每帧报错） | 改用 `core/screentriangle`（输出 location0 `texCoord`，与 `asvo_cas.fsh` 输入一致） |
| ASVO 自带引导找不到其资源路径（本模组已用另一路径 staging） | `AsvoDriverBootstrap` 预启动短路：复用已 staging 的 Loader，仅补设 `MESA_KK_MFX=1` |

## 未做的测试

- 未在 M1–M4 或其它 macOS 26.x 小版本上重复实机测试。
- Sodium 视频设置页的 UI 交互未逐项点按验证（入口点按 Sodium API 编译通过并注册，启动日志无相关错误）。
- 未验证 OpenGL 回退路径（本模组只影响 Vulkan）。
- Iris 阴影缩放需加载带光影的 Iris 才能观察实际效果（mixin 门控与应用已验证）。

## 4. 真实崩溃修复：`All texture views must be the same size`（1.1.1）

### 用户日志诊断（2026-12-21/22，Minecraft 26.4.1，HMCL，Java 27）

两次崩溃栈完全一致：

```text
java.lang.IllegalArgumentException: All texture views must be the same size to start a RenderPass
  at RenderPassDescriptor$Builder.withAttachment(RenderPassDescriptor.java:70/77)
  at CommandEncoder.createRenderPass(CommandEncoder.java:55)
  at GameRenderer.renderItemInHand(GameRenderer.java:398)
  at GameRenderer.render3dHud(GameRenderer.java:702)
  at GameRenderer.renderLevel(GameRenderer.java:688)
```

**根因**：`render3dHud` 在 `consistentDepthRequired = !appliedPostEffects.isEmpty()`
（存在已应用后期效果）时，RenderPass 的**颜色**取自被本模组替换为缩放目标的
`mainRenderTarget`，**深度**取自保持原生窗口尺寸的 `hud3DTarget` → 二者尺寸不一致 →
`RenderPassDescriptor` 抛出。触发需要同时满足：缩放激活 + 后期效果已应用
（用户环境中 `minecraft:end_of_frame` 被成功解析；该资源不在原版 jar/资源索引中，
由用户环境的其他组件提供）。此前 26.4 测试环境缺少该资源（日志
`Requested post effect does not exist: minecraft:end_of_frame`），故未暴露此路径。

### 确定性复现（修复前）

测试配方（可重复）：

1. 合成资源包 `run/resourcepacks/kk-eof-test.zip`，提供
   `assets/minecraft/post_effect/end_of_frame.json`（内容取自原版 `invert.json`，
   仅引用 `minecraft:main`，合法）；`pack.mcmeta` 需带 26.4 必需的
   `min_format`/`max_format`；`options.txt` 中写
   `resourcePacks:["file/kk-eof-test.zip"]`（**本版本 zip 包 ID 带 `.zip` 后缀**）；
2. `config/asvo.properties`：`dynamic_resolution=false`、`render_scale=0.5`
   （强制缩放激活）；
3. `build.gradle` runClient 加 `programArgs '--quickPlaySingleplayer', 'New World'`
   （确定性进世界，第一人称）。

结果（未修复代码）：进世界 **3 秒内**复现与用户**逐帧一致**的崩溃栈。

### 修复与验证（1.1.1）

`GameRendererUpscaleMixin` 将 `hud3DTarget` 与 `mainRenderTarget` 一起处理：
缩放激活时创建同比例的深度-only `TextureTarget`（`ASVO Scaled HUD 3D`）并交换字段，
在三个还原点（帧首中断恢复、`applyPostEffects` 后的超分结束、`close`）同步还原，
并在关闭时销毁缩放目标。

- **同复现环境（后期效果 + 0.5 缩放 + 自动进世界）**：修复前 3 秒崩溃；
  修复后连续运行 **100 秒+ 零异常**，`Upscaler active (scale=0.5, -75% pixels)`，
  `end_of_frame` 后期效果每帧生效（一致深度路径全程激活）；
- **默认配置回归**（DRS + 0.75 缩放、无测试资源包）：正常进入世界，超分/DRS 日志正常，无崩溃。
