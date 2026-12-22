<p align="center"><img src="docs/icon.png" width="128" alt="Routify 应用图标"></p>

<h1 align="center">Routify（中文界面版）</h1>

将 Android 手机变成智能网络路由器：通过手机热点共享网络，并可将已连接设备的流量转发到 VLESS 或 VMess 服务器。支持逐台设备查看网速、限制速度和设置流量上限。

> 当前版本：1.0。项目适用于 Android 10 及以上版本。热点设备的独立速度限制和流量统计需要 Root 权限，并且目前支持 IPv4 客户端。

## 界面截图

| 热点共享 | 已连接设备 | VPN |
| --- | --- | --- |
| <img src="docs/screenshots/01-tethering.png" width="240" alt="热点共享界面"> | <img src="docs/screenshots/02-clients.png" width="240" alt="已连接设备界面"> | <img src="docs/screenshots/03-vpn.png" width="240" alt="VPN 界面"> |
| **已保存的服务器** | **设置** | |
| <img src="docs/screenshots/04-servers.png" width="240" alt="已保存的服务器"> | <img src="docs/screenshots/05-settings.png" width="240" alt="设置界面"> | |

## 主要功能

应用包含四个主要页面：

1. **热点共享**：开启 Wi-Fi 热点、临时热点，或启动 Wi-Fi Direct 中继器（适用于无法同时开启 Wi-Fi 和热点的手机）。
2. **已连接设备**：查看连接到热点的设备、实时上下行速度和流量用量。可以为每台设备单独设置速度限制和流量上限。未设置限额时，设备可以使用全部可用带宽。此功能需要 Root 权限，目前适用于 IPv4 客户端。
3. **VPN**：粘贴 `vless://` 或 `vmess://` 分享链接，也可以手动填写服务器地址、端口、用户 ID、Host、Path 和 SNI。底层使用 Xray-core。
4. **设置**：调整主题、VPN 覆盖范围、自动启动、日志详细程度、错误日志，以及所有设备的默认限额。

## VPN 工作模式

- **Root 模式**：将热点设备的 TCP 和 DNS 流量重定向到代理服务器。如果手机内核支持 TPROXY，也可以代理 UDP 流量。
- **代理模式（无需 Root）**：Routify 在本机开启 HTTP（8080 端口）和 SOCKS（1080 端口）代理。连接热点的设备需要在 Wi-Fi 设置中手动填写代理地址。只有遵循 Wi-Fi 代理设置的应用会经过代理。
- 代理默认不设置用户名和密码，因此任何能够连接到你热点的设备都可能使用该代理。请妥善管理热点密码。
- **自动模式**（默认）：Root 可用时使用 Root 模式，否则使用代理模式。
- **连接功能的作用范围**：可以选择仅本机、仅其他设备，或同时作用于本机和其他设备。首次使用时 Android 会请求 VPN 权限。Routify 自身不会被重复转发到该 VPN，以避免代理循环。
- **自动启动服务**：默认关闭。重新打开 Routify 时，可以恢复上次启用的 VPN、中继器、热点和蓝牙共享。Android 可能会要求授予“修改系统设置”权限。
- **保持连接稳定**：持续检测代理隧道状态，连接中断时自动尝试重连。
- **多路复用（Mux）**：默认开启。尽可能复用已建立的连接，减少频繁创建连接带来的开销。

## 证书设置

默认情况下，Routify 会验证服务器的 TLS 证书。如果你使用自己的服务器，且证书已过期或为自签名证书，可以在设置中启用“允许不受信任的服务器证书”。应用会读取服务器当前提供的证书，并固定其 SHA-256 指纹。除非明确了解风险，否则请保持关闭。

## 使用要求

- Android 10 或更高版本（API 29+）。
- Root 模式、热点设备独立速度限制、流量统计和部分热点管理功能需要 Root 权限。
- 代理模式不需要 Root，但其他设备必须手动配置代理。
- 速度和流量限制目前针对 IPv4 客户端。

## 下载

前往 [Releases 发布页](https://github.com/zz213119/Routify/releases) 下载 APK。

也可以使用 [最新版 APK 直链](https://github.com/zz213119/Routify/releases/latest/download/Routify.apk)。

## 从源码构建

项目使用 Gradle 构建。GitHub Actions 会自动构建发布版本；测试工作流会构建调试 APK，并在 Android 模拟器中检查应用是否可以启动。

## 许可证与致谢

本项目采用 [Apache License 2.0](LICENSE) 开源许可证。

第三方组件及其许可证信息见 [NOTICE](NOTICE)。

<!-- CI verification branch: no application source changes -->
<!-- Trigger Android build verification -->
