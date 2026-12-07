# OpenGym · 训练手记

个人健身日志，支持签到、饮食热量、动作查询、训练记录和周统计。见[需求分析](docs/requirements.md)。

## 在 IntelliJ IDEA 运行
打开项目根目录并导入 pom.xml。选择 JDK 17 或更高版本，等待 Maven 同步完成。选择共享运行配置 OpenGym，或点击 OpenGymApplication.main 旁的运行按钮。浏览器访问 http://127.0.0.1:8000 。端口 8000 每次仅运行一个实例。

## 命令行
在仓库根目录执行：

```sh
mvn clean package
java -jar target/opengym-0.1.0.jar
```

手机和电脑连接同一可信 Wi-Fi 时，可在启动参数中添加 `--server.address=0.0.0.0`，手机打开 http://电脑局域网地址:8000 。此模式允许能访问该端口的人编辑日志。

## 数据与源码
Java 源码位于 src/main/java/com/opengym。src/main/resources 包含建表脚本、动作种子数据和网页资源。默认连接本机 MySQL 的 opengym 库。启动前创建该库，在项目根目录的 .env 中设置 spring.datasource.password，默认账号为 opengym。启动时自动建表并补齐动作库。可使用 mysqldump 备份。

## 食物数据与照片

饮食目录使用 USDA FoodData Central 的 SR Legacy（2018 年 4 月）数据，单位为每 100 克可食部分的千卡。food-catalog.tsv 第一列为可在 FoodData Central 查询的 FDC ID，末列保留英文原始条目。每条饮食日志保存录入时的名称和热量密度。[数据下载](https://fdc.nal.usda.gov/download-datasets/) · [CC0 数据许可](https://fdc.nal.usda.gov/api-guide/)

食物实拍图来自 Mihai Oltean 的 Fruits-360，按 CC BY-SA 4.0 提供。食物选择页底部可查看每张照片的原文件链接。[照片署名与许可](src/main/resources/static/food-photos/credits.txt)
## 发布源码

在 GitHub 创建空仓库，替换地址并执行：

```sh
git remote add origin https://github.com/YOUR-NAME/openGym.git
git push -u origin main
```

个人日志及本机 IDE 状态已从 Git 排除，.run 目录包含项目共享运行配置。
