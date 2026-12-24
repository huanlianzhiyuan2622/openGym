# OpenGym 团课抢课

## 先跑起来

沿用项目的 MySQL、Redis 6.2+ 和登录配置。Spring Boot 启动时执行 `schema.sql`，自动补建 `course_session` 和 `course_booking`。不需要单独安装消息队列。使用独立、可持久化的单实例 Redis，预留内存，避免淘汰队列数据。当前脚本访问多个键，不支持 Redis Cluster 跨槽执行。

1. 用自己的账号登录，在 MySQL 中按手机号查询 `users.id`。手机号按含国家码的格式保存。
2. 在本地 `.env` 增加 `opengym.course.admin-user-ids=1,2`，把示例值换成实际管理员 ID。只配置一个账号时填一个数字。未配置时无人能发布或取消场次。
3. 重启后在「训练 → 团课抢课 → 发布课程」填写课程信息，开抢早于开课，结束晚于开课。将开抢时间设在刚过去的一分钟即可立即体验。
4. 用另一个账号抢课。先看到「处理中」，确认后显示「已预约」。点击「退课」后另一个人就能抢空出的名额。取消整场课程会使有效预约失效。
5. 所有时间按北京时间展示。允许同一人预约不同场次，不检查时间冲突，预约不计入训练记录。一个人每场保留最近一次预约，退后重抢会更换编号。

## 只剩最后一个名额时会发生什么

假设余量是 1。小明和小红同时查询，都看到 1。如果各自根据查询结果执行登记，就可能写入两条预约。解决办法是让判断和占位连续完成，中间不允许其他抢课请求插入。

### 第一步，Redis 决定谁先拿到名额

从 [grab.lua](../src/main/resources/course/grab.lua) 开始读。服务器从登录会话取得用户 ID，生成随机预约编号，交给 Redis。脚本读取 Redis 当前时间，按 `开抢时间 ≤ 当前时间 < 上课时间` 判断。调快手机时间不会提前拿到名额。

小明的脚本先执行，没查到占位，余量为 1。脚本把请求写入 `stream:course:booking`，扣减余量，并在 `course:users:场次ID` 中写入「用户 → 预约编号:消息编号」。小红接着执行时只能看到 0。小明重复点击会先查到自己的编号，即使满员也能找回原结果。

Redis 顺序执行脚本，其他请求看不到中间状态。Lua 遇到运行时错误不会自动撤回之前的写入，所以先检查数据，再入队，随后扣库存。极端故障还需要对账。页面显示的余量是快照，只有脚本能决定此次请求是否占位。

### 第二步，后台把占位变成正式预约

1000 人抢 10 个名额时，正常情况下只有 10 条新消息进入队列。请求线程不等待数据库写入。前端收到 `PENDING` 后每秒查询一次本人结果，数据库提交后才显示成功。

[CourseConsumer](../src/main/java/com/opengym/course/CourseConsumer.java) 从 `course-group` 消费组分批读取消息。[CourseServiceImpl](../src/main/java/com/opengym/service/impl/CourseServiceImpl.java) 在同一个事务内完成以下操作。

1. 锁住场次，检查是否停课、版本是否匹配。以脚本入队时刻判断资格，排队耗时不会让开课前抢到的请求过期。
2. 查询该用户当前的预约。相同编号被重复投递时直接沿用已有结果。不同编号还要核对 Redis 中的占位，防止退课后旧消息覆盖新预约。
3. 只有 `booked < capacity` 才能将已预约人数加一。再写入预约，联合主键 `(course_id, user_id)` 保证每人每场只有一行。写入失败时整个事务回滚。
4. 提交后由 [finish.lua](../src/main/resources/course/finish.lua) 更新结果，去掉占位上的消息编号，确认并删除消息。异常导致结果不确定时保留消息，等待重试。

如果进程刚提交数据库就退出，新消费者会再次看到这条消息。它先认出同一个预约编号，人数不会再增加。这就是幂等。消费者每 10 秒检查待确认消息，认领空闲至少 30 秒的记录。

### 第三步，退课与异常恢复

退课时先提交 MySQL 的状态和人数变化，再用原预约编号释放 Redis 名额。重复退课只释放一次。如果小明退掉 A、重新抢到 B，延迟到达的 A 不能释放 B。管理员取消场次时，先在事务中停课、递增版本、作废有效预约，再刷新 Redis。即使刷新之前有人短暂拿到预占，旧版本也无法落库。

[sync.lua](../src/main/resources/course/sync.lua) 每 30 秒核对未结束场次。它把数据库已确认名单与流中仍待处理的占位按用户合并，再计算余量。占位表整体丢失时从专用流查找未完成消息。发布后立即执行一次核对。元数据丢失或连续 90 秒没有刷新时暂停接受新占位。

Redis 断连会影响项目原有的登录会话。恢复后如会话丢失需重新登录。已提交的预约可以从 MySQL 恢复。如果 Redis 连同尚未落库的 Stream 消息全部丢失，无法还原这些预占，用户需刷新后重新抢课。不要手动清空 Stream。专用流积压很大时全量扫描会阻塞 Redis，需关注队列长度、待确认数量和消费者错误日志。

## 接口速查

所有接口都要求登录。发布请求使用 JSON，字段为 `name`、`coach`、`location`、`capacity`、`opens`、`starts`、`ends`，后三项为 Unix 毫秒时间戳。

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | /api/courses | 服务器时间、管理权限、场次及本人占位 |
| POST | /api/courses/{id}/grab | 返回 ticket 和 status，未占位时 ticket 为空 |
| GET | /api/course-bookings/{ticket} | 仅查询本人结果 |
| GET | /api/course-bookings/mine | 已落库的最新预约及历史场次，页面另合并处理中记录 |
| POST | /api/course-bookings/{ticket}/cancel | 开课前退课 |
| POST | /api/admin/courses | 发布并返回场次 ID |
| POST | /api/admin/courses/{id}/cancel | 取消整场课程 |

## 复现压测

使用独立的本机 MySQL 端口 13316 和 Redis 端口 16389（库 0）。在该 MySQL 实例创建 `course_test` 数据库，字符集用 utf8mb4。测试会初始化项目表、写入 1000 个测试用户及测试场次、生成登录会话并消费专用队列。不要将这些端口转发到业务实例。测试保留数据便于核对，每次自动创建新的场次。

在 PowerShell 中通过环境变量 `COURSE_TEST_USER`、`COURSE_TEST_PASSWORD` 提供隔离库账号，默认 root 和空密码。测试 Redis 使用本机无密码实例。运行以下命令。

```powershell
mvn test
.\scripts\course-load.ps1
# Maven 未加入 PATH 时可以指定 -Maven 参数
.\scripts\course-load.ps1 -Maven 'D:\tools\maven\bin\mvn.cmd'
```

测试通过真实 HTTP 请求调用随机端口上的 Spring Boot，100 个工作线程并发发送，先暂停自动消费以观察排队，再调用真实消费者并检查数据库和 Redis。下表为本机一次运行的结果，包含登录会话校验，不含测试账号准备和异步落库时间。P95 表示约 95% 的请求在该时间内返回。两轮共享同一 JVM，后一轮已经预热。

| 场景 | 批次耗时 | 请求/秒 | P95 | 最终有效预约 | 剩余名额 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1000 个账号抢 10 个名额 | 0.749 秒 | 1334.7 | 263.0 毫秒 | 10 | 0 |
| 同一账号请求 100 次，容量 10 | 0.050 秒 | 2003.1 | 27.7 毫秒 | 1 | 9 |

用以下 SQL 比较场次计数与正式预约数。后台处理完成后，Redis 余量应等于容量减去正式预约数。处理中还要减去未落库的预占。

```sql
SELECT c.id, c.capacity, c.booked, COUNT(b.ticket) AS confirmed
FROM course_session c
LEFT JOIN course_booking b ON b.course_id = c.id AND b.status = 'CONFIRMED'
GROUP BY c.id, c.capacity, c.booked
ORDER BY c.id DESC;
```

```text
GET course:stock:1
XLEN stream:course:booking
XPENDING stream:course:booking course-group
```

把第一条命令末尾的 1 换成实际场次 ID。测试还会模拟消费者读完消息就停止、占位缓存丢失、重复退课、重抢后收到旧消息、排队期间取消场次和越权操作。

## 面试时可以这样介绍

我用 Redis Lua 把时间校验、每人限抢、库存扣减和消息入队放在一次脚本执行里。抢到预占后，Redis Streams 把数据库写入分批交给消费者。MySQL 用事务、条件更新和联合主键守住人数上限。消费者可能重复收到消息，所以我用预约编号保证重复处理只生效一次。退课后新预约使用不同编号，旧消息无法释放新名额。测试时我同时检查 HTTP 返回、数据库名单和 Redis 剩余数，分别验证响应速度和最终结果。
