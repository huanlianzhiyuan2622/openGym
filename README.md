# OpenGym · 训练手记

个人健身日志，支持签到、饮食热量、动作查询、训练计划、逐组训练记录和周统计。见[需求分析](docs/requirements.md)。

在首页的「今日训练计划」选择「开始训练」，填写实际重量、次数或时长。可以跳过未做的动作，至少记录一个动作才能提交。固定周计划按训练日记录完成状态，循环计划完成后在下一个训练日推进。通过「记录」回到当天日志，可以按训练场次查看计划名称、训练日和实练数据。历史场次保留保存时的计划名称和训练日，之后修改或删除计划不会改写它。

## 在 IntelliJ IDEA 运行
打开项目根目录并导入 pom.xml。选择 JDK 17 或更高版本，等待 Maven 同步完成。选择共享运行配置 OpenGym，或点击 OpenGymApplication.main 旁的运行按钮。浏览器访问 http://127.0.0.1:8000 。端口 8000 每次仅运行一个实例。

## 命令行
在仓库根目录执行：

```sh
mvn clean package
java -jar target/opengym-0.1.0.jar
```

手机和电脑连接同一可信 Wi-Fi 时，可在启动参数中添加 `--server.address=0.0.0.0`，手机打开 http://电脑局域网地址:8000 。对外提供服务时使用 HTTPS，并设置 `opengym.auth.secure-cookie=true`。如果由反向代理终结 HTTPS，限制应用端口仅供代理访问，由代理覆盖客户端传入的转发头，再设置 `server.forward-headers-strategy=framework`。

## Android 测试版

Android 7.0 及以上可安装。手机和电脑连接同一可信 Wi-Fi 后，在 IDEA 停止当前 OpenGym 实例，再运行 **OpenGym LAN**。App 内点「服务器」可输入电脑的局域网 IPv4 地址，例如 `http://192.168.1.10:8000`。如果连不上，可先在手机浏览器测试相同地址。应用与网页共用账号和训练数据，使用时需要连接 OpenGym 服务。

在 Windows 上重新构建测试 APK 时，安装 Android SDK Platform 35 和 Build Tools 35.0.0，并配置 JDK 的 `JAVA_HOME` 和 SDK 的 `ANDROID_HOME`。在仓库根目录用 PowerShell 执行下列命令，将地址替换为实际服务地址。公网服务使用 HTTPS。

```powershell
.\android\build-apk.ps1 -ServerUrl 'http://192.168.1.10:8000'
```

安装包输出到 `out/OpenGym-android-debug.apk`。脚本使用当前 Windows 用户目录下的 `.android/opengym-debug.jks` 进行测试签名，覆盖安装时使用同一签名。

## 团课抢课

登录后打开「训练」→「团课抢课」查看场次和我的预约。开抢后每人每场限一个名额，开课前可退课。时间按北京时间显示。

管理员默认为空。在本地 `.env` 中设置 `opengym.course.admin-user-ids=1,2`，将示例数字替换为实际管理员的 `users.id`，重启后即可发布和取消场次。详见[抢课实现、故障恢复和压测](docs/course-seckill.md)。

## 拍照查器械和动作

登录后打开「训练」→「拍照查器械和动作」。可以拍摄器械正面、铭牌或完整训练姿势，也可以选择已有照片。确认预览后点「开始识别」，从候选动作查看说明或记入训练。

使用 OpenAI 时，在项目根目录的 `.env` 添加以下配置，然后重启 OpenGym。

```properties
opengym.vision.api-key=你的 API Key
opengym.vision.model=gpt-4.1-mini
```

也可设置 `opengym.vision.endpoint` 指向自选服务的完整 Chat Completions 地址，并指定支持图像输入和 JSON 输出的模型；无鉴权的本地服务可省略密钥。提交识别时，OpenGym 会把压缩后的照片发送给所配置的服务。OpenGym 不保存照片到训练记录。

## 登录配置

登录需要 Redis 6.2 或更高版本。默认连接 `localhost:6379`。可在项目根目录的 `.env` 里设置 `spring.data.redis.host`、`spring.data.redis.port` 和 `spring.data.redis.password`。

短信生产环境在 `.env` 中配置以下两项，并接入你的短信网关。OpenGym 向该 HTTPS 地址发送 JSON POST，请求头为 `Authorization: Bearer <访问令牌>`，请求体为 `{"phone":"+8613800000000","code":"123456"}`。网关接受发送请求后返回 HTTP 2xx。网关负责选择供应商和短信模板。

```properties
opengym.auth.sms.webhook-url=https://sms.example.com/send
opengym.auth.sms.webhook-token=replace-me
```

本机开发可设置 `opengym.auth.sms.log-codes=true`，从应用日志读取验证码。生产环境保持该配置关闭。手机号当前接受中国大陆号码，可输入 11 位号码或带 `+86` 的号码。

首次用短信验证码登录会创建账号。登录后在「账号」里可设置初始密码，此后可选择手机号与密码登录。验证码 5 分钟有效，可使用一次，输错 5 次失效。同一手机号需间隔 60 秒再获取验证码。Token 通过 HttpOnly Cookie 保存，连续 30 分钟未访问需重新登录。退出登录会撤销当前 Token。

### 登录 API

| 方法 | 路径 | 请求 |
| --- | --- | --- |
| POST | `/api/auth/sms/send` | JSON `phone` |
| POST | `/api/auth/login/sms` | JSON `phone`、`code` |
| POST | `/api/auth/login/password` | JSON `phone`、`password` |
| GET | `/api/auth/me` | 查询当前账号 |
| POST | `/api/auth/password` | JSON `password`，为当前账号设置初始密码 |
| POST | `/api/auth/logout` | 撤销当前登录 |

浏览器默认使用 Cookie。API 客户端可在登录请求加上 `?bearer=true` 获取响应中的 `token`，后续请求使用 `Authorization: Bearer <token>`。第一个拦截器读取 Token、恢复用户身份并续期，第二个拦截器对受保护的接口检查登录状态。

### 升级已有数据库

新安装会直接创建带 `user_id` 的日志表。已有数据库在启动时会补齐旧表结构。如果应用账号缺少 `ALTER` 权限，请停止 OpenGym，在 IntelliJ IDEA 的 **Database** 工具窗口用 MySQL 管理员账号打开 SQL 控制台，选中应用连接的库后执行下列查询。默认库名为 `opengym`。

```sql
SELECT TABLE_NAME, COUNT(CASE WHEN COLUMN_NAME = 'user_id' THEN 1 END) AS has_user_id
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('checkins', 'foods', 'workouts')
GROUP BY TABLE_NAME;
```

只执行查询结果中 `has_user_id` 为 `0` 的表对应的语句。执行完后用原来的应用账号重新启动 OpenGym。

```sql
ALTER TABLE checkins
    ADD COLUMN user_id BIGINT NOT NULL DEFAULT 0,
    DROP PRIMARY KEY, ADD PRIMARY KEY (user_id, day);
ALTER TABLE foods
    ADD COLUMN user_id BIGINT NOT NULL DEFAULT 0, ADD INDEX (user_id, day);
ALTER TABLE workouts
    ADD COLUMN user_id BIGINT NOT NULL DEFAULT 0, ADD INDEX (user_id, day);
```

### 接管升级前的日志

升级保留旧签到、饮食和训练记录，并标记 `user_id=0`。旧记录在指定账号前对所有登录用户隐藏。先备份数据库，让目标账号完成首次登录，再由数据库管理员执行下列语句，将手机号替换为目标账号的实际号码。确认查询得到账号 ID 后再继续。若目标账号当天已签到，则合并为一次签到。

```sql
SET @owner_id = (SELECT id FROM users WHERE phone = '+8613800000000');
SELECT @owner_id;

START TRANSACTION;
INSERT INTO checkins(day, user_id)
SELECT day, @owner_id FROM checkins WHERE user_id = 0 AND @owner_id IS NOT NULL
ON DUPLICATE KEY UPDATE user_id = @owner_id;
DELETE FROM checkins WHERE user_id = 0 AND @owner_id IS NOT NULL;
UPDATE foods SET user_id = @owner_id WHERE user_id = 0 AND @owner_id IS NOT NULL;
UPDATE workouts SET user_id = @owner_id WHERE user_id = 0 AND @owner_id IS NOT NULL;
COMMIT;
```

## 数据与源码
Java 源码位于 src/main/java/com/opengym。src/main/resources 包含建表脚本、动作种子数据和网页资源。默认连接本机 MySQL 的 opengym 库。启动前创建该库，在项目根目录的 .env 中设置 spring.datasource.password，默认账号为 opengym。启动时自动建表并补齐动作库。可使用 mysqldump 备份。

## 食物数据与照片

饮食目录使用 USDA FoodData Central 的 SR Legacy（2018 年 4 月）数据，单位为每 100 克可食部分的千卡。food-catalog.tsv 第一列为可在 FoodData Central 查询的 FDC ID，末列保留英文原始条目。每条饮食日志保存录入时的名称和热量密度。[数据下载](https://fdc.nal.usda.gov/download-datasets/) · [CC0 数据许可](https://fdc.nal.usda.gov/api-guide/)

食物实拍图来自 Mihai Oltean 的 Fruits-360，按 CC BY-SA 4.0 提供。食物选择页底部可查看每张照片的原文件链接。[照片署名与许可](src/main/resources/static/food-photos/credits.txt)
## 动作库来源

器械动作扩充参考 [Free Exercise DB](https://github.com/yuhonas/free-exercise-db) 的动作条目和 [Life Fitness 器械目录](https://support.lifefitness.com/hc/en-us/articles/360043013553-Life-Fitness-Insignia-Series) 的铭牌名称。Free Exercise DB 以 [Unlicense](https://github.com/yuhonas/free-exercise-db/blob/main/LICENSE.md) 发布。OpenGym 使用本地整理的中文动作说明和中英文别名。

## 发布源码

在 GitHub 创建空仓库，替换地址并执行：

```sh
git remote add origin https://github.com/YOUR-NAME/openGym.git
git push -u origin main
```

个人日志及本机 IDE 状态已从 Git 排除，.run 目录包含项目共享运行配置。

## 每日统计与成就

首页从 `GET /api/day?day=YYYY-MM-DD` 的 `statistics` 读取实时统计。当天的自由训练合为一场，计划训练按实际场次累计。容量只计算已记录的重量乘以次数，计时训练单独累计分钟数。

个人主页从 `GET /api/achievements` 读取六项成就。首页和个人主页通过 `GET /api/achievements/unread` 获取提醒，展示后向 `POST /api/achievements/read` 提交编码数组，例如 `["FIRST_WORKOUT"]`。成就在后台按有效记录重算，已解锁的成就永久保留。首次启动自动分批补发，未来日期按服务端自然日生效。

业务事务同时写入 MySQL 发件箱。Redis 6.2 需允许 Streams 消费组及 Lua 脚本，专用流为 `opengym:achievement:events`，消费组为 `achievement-group`。同一环境的实例应连接同一个 MySQL 库和 Redis 库，测试环境需独立隔离。Redis 投递超时自动重试，登录与会话仍依赖 Redis。

消费失败连续达到 5 次后，先查看异常原因，修复后按具体事件编号重新投递。以下更新中的问号代表待重试的事件 ID。

```sql
SELECT id, user_id, event_type, business_day, last_error
FROM achievement_outbox WHERE status = 'FAILED';

UPDATE achievement_outbox
SET status = 'READY', attempts = 0, next_run = NOW(3), last_error = NULL
WHERE id = ? AND status = 'FAILED';
```

运行 `mvn test` 验证统计和成就规则。已完成的普通事件及其消费日志保留 30 天，历史补发标记长期保留。
