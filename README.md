# WeChat IM - 即时通信聊天桌面 APP

基于 **Electron + Vue 3 + Spring Boot + WebSocket + WebRTC** 的桌面即时通信应用。

## 功能特性

- ✅ 账号注册 / 登录 / 登录失败锁定 / 退出注销
- ✅ 好友搜索、申请、审批、删除、分组管理
- ✅ 单聊与群聊：文字、表情、语音、视频、文件
- ✅ 消息本地持久化（SQLite 按账号隔离）
- ✅ 离线消息补投（30 天）
- ✅ 消息状态机（发送中 / 已发送 / 失败重试）
- ✅ 好友动态（文字 + 图片 / 视频）
- ✅ 云端文件空间（配额管理）
- ✅ 一对一语音 / 视频通话（WebRTC P2P）
- ✅ 审计日志、定时清理、TraceId 追踪

## 技术栈

| 层 | 技术 |
|----|------|
| 桌面壳 | Electron 30 + TypeScript |
| 前端框架 | Vue 3 + Vite + Pinia + Element Plus |
| 本地存储 | better-sqlite3（按 userId 分库） |
| 后端 | Spring Boot 3.2.5 + Java 17 |
| ORM | MyBatis-Plus 3.5.5 |
| 数据库 | MySQL 8.0（utf8mb4） |
| 认证 | JWT (HS512) + BCrypt |
| 实时通信 | Spring WebSocket（心跳 + 指数退避重连） |
| 音视频 | WebRTC P2P + WebSocket 信令 |
| 文件存储 | 本地磁盘（分片上传 + MD5 校验） |

## 快速开始

### 前置依赖

- JDK 17+
- Maven 3.8+（或使用 IDEA 内置 Maven）
- Node.js 18+
- MySQL 8.0

### 1. 初始化数据库

```bash
mysql -uroot -p < wechat-server/src/main/resources/db/V1__init.sql
```

### 2. 配置环境变量

```bash
cp .env.example .env
# 编辑 .env，至少修改 WECHAT_JWT_SECRET 和数据库密码
```

### 3. 一键启动（Windows）

双击 `start-dev.bat`，或：

```cmd
start-dev.bat
```

### 3. 一键启动（Linux / macOS / git-bash）

```bash
chmod +x start-dev.sh
./start-dev.sh
```

### 4. 分别启动

**后端：**

```bash
cd wechat-server
mvn spring-boot:run
# 默认端口 8080
```

**前端：**

```bash
cd wechat-desktop
npm install
npm run dev
# Electron 自动弹出窗口
```

## 测试

**后端单元测试：**

```bash
cd wechat-server
mvn test
```

**前端测试：**

```bash
cd wechat-desktop
npm test
```

## 打包发布

**后端可运行 JAR：**

```bash
cd wechat-server
mvn clean package
# 产物：target/wechat-server.jar
java -jar target/wechat-server.jar
```

**桌面安装包（Windows x64）：**

```bash
cd wechat-desktop
npm run package
# 产物：release/WeChatIM-1.0.0-win-x64-setup.exe
```

## 项目结构

```
wechat/
├── start-dev.bat / start-dev.sh      # 一键启动
├── .env.example                       # 环境变量样例
├── .codeartsdoer/specs/wechat_im/     # 需求/设计/任务文档
├── wechat-server/                     # Spring Boot 后端
│   ├── src/main/java/com/zhibo/wechat/
│   │   ├── common/                    # Result/ErrorCode/BizException/全局异常
│   │   ├── config/                    # MyBatis/Web/WebSocket/定时任务/TraceId
│   │   ├── security/                  # JWT/登录锁定/黑名单
│   │   ├── entity/                    # 14 个实体
│   │   ├── mapper/                    # MyBatis-Plus Mapper
│   │   ├── dto/                       # 请求/响应 DTO
│   │   ├── service/                   # 业务接口 + 实现
│   │   ├── controller/                # REST 接口
│   │   └── websocket/                 # WS 握手认证 + 消息分发
│   └── src/main/resources/
│       ├── application.yml
│       └── db/V1__init.sql            # 数据库初始化脚本
└── wechat-desktop/                    # Electron 客户端
    ├── src/
    │   ├── shared/types.ts            # 前后端共享契约
    │   ├── main/                      # Electron 主进程 + SQLite
    │   ├── preload/                   # IPC 白名单桥
    │   └── renderer/                  # Vue 3 渲染进程
    │       ├── api/                   # REST 调用
    │       ├── services/              # http / WebSocket / WebRTC
    │       ├── store/                 # Pinia 状态管理
    │       ├── components/global/     # 全局弹窗/传输中心/通话容器
    │       └── views/                 # 登录/注册/聊天/好友/群/动态/云盘
    └── electron-builder.yml
```

## 接口契约

统一响应：`{ code: 200, message: "success", data: T }`

错误码：
- `200` 成功
- `400/401/403/404/429/500` 通用
- `1xxx` 认证 / `2xxx` 好友 / `3xxx` 分组 / `4xxx` 群聊
- `5xxx` 动态 / `6xxx` 云文件 / `7xxx` 通话 / `8xxx` 消息

## 默认配置（暂定值，可配置）

| 配置项 | 默认值 |
|--------|--------|
| 单文件大小上限 | 100 MB |
| 单用户云配额 | 1024 MB |
| 离线消息保留 | 30 天 |
| 登录失败锁定 | 5 次失败锁 5 分钟 |
| 呼叫振铃超时 | 60 秒 |
| 通话断网重连 | 30 秒 |
| 审计日志保留 | 180 天 |

## 文档

- 需求规格：`.codeartsdoer/specs/wechat_im/spec.md`
- 技术设计：`.codeartsdoer/specs/wechat_im/design.md`
- 任务清单：`.codeartsdoer/specs/wechat_im/tasks.md`

## License

MIT