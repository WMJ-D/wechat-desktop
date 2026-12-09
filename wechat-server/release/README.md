# 桌面客户端安装包发布目录

当前发布：**1.1.4**（`WeChatIM-1.1.4-win-x64-setup.exe`，约 85 MB）。
后续发布新版本时，用真实安装包覆盖本目录的同名文件，并同步更新 `version.json`。

把打包好的安装包（`npm run package` 产出的 `WeChatIM-<版本>-win-x64-setup.exe`）放到**本目录**，
并维护同目录下的 `version.json`，客户端会通过 `GET /api/v1/app/version` 探针获取版本信息。

## version.json 字段

| 字段 | 说明 |
|---|---|
| `version` | 版本号，客户端与自身版本比较，高于当前版本时提示更新（如 `1.1.4`） |
| `fileName` | 本目录下的安装包文件名，客户端点击后从 `/api/v1/app/download` 下载 |
| `size` | 安装包字节数（可选，用于展示） |
| `publishedAt` | 发布时间（可选，ISO 格式） |
| `notes` | 更新说明（可选，展示在更新提示里） |
| `mandatory` | 是否强制更新（可选，`true` 时客户端不提供「稍后」选项） |

## 发布步骤

1. 在 `wechat-desktop` 执行 `npm run package`，得到 `release/WeChatIM-<版本>-win-x64-setup.exe`；
2. 把该安装包复制到本目录（覆盖同名文件）；
3. 把 `version.json` 的 `version` / `fileName` / `size` / `publishedAt` / `notes` 改成实际值；
4. `version.json` 改动后无需重启后端，下次探针请求即生效；若修改了发布目录配置，则需重启后端。

## 客户端表现

- 启动时探针 `GET /api/v1/app/version`（免鉴权），与客户端自身版本比较；
- 有新版本时，侧栏**左下角**出现带红点的下载图标，鼠标悬停显示新版本号，点击即下载；
- 下载由主进程直接落盘到系统「下载」目录，文件名取自 `version.json` 的 `fileName`，
  完成后在资源管理器中定位该文件；
- 后端未部署版本清单或网络不通时静默失败，不弹提示。

## 目录可配置

发布目录由配置项 `wechat.release-dir` 决定，默认 `./release`（相对后端工作目录），
也可通过环境变量 `WECHAT_RELEASE_DIR` 指定。
