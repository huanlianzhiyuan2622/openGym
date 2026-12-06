# OpenGym · 训练手记

手机优先的个人健身日志，支持签到、饮食热量、动作查询、逐组训练记录及周统计。需求见 [需求分析](docs/requirements.md)。

## 在电脑上运行
安装 Python 3.8 或以上版本，在仓库根目录执行：

```sh
python app.py
```

打开 http://127.0.0.1:8000 。仅使用 Python 标准库。首次启动自动创建 data/opengym.db 并导入 exercises.tsv 中的动作；重启继续使用原数据库。

## 在手机上使用
手机与电脑连接同一可信 Wi-Fi，在电脑执行：

```sh
python app.py --host 0.0.0.0 --port 8000
```

Windows 上用 ipconfig 查看无线网卡的 IPv4 地址，手机打开 http://电脑局域网地址:8000 。如防火墙提示，允许专用网络访问。此模式无账号，同一网络中能访问端口的人都能编辑日志。停止服务按 Ctrl+C。备份时先停止服务，再复制 data/opengym.db。

## 发布源码
在 GitHub 新建空仓库，然后在本项目目录运行以下命令（替换仓库地址）：

```sh
git remote add origin https://github.com/YOUR-NAME/openGym.git
git push -u origin main
```

个人数据库排除在 Git 外。克隆后按上述启动步骤即可获得空白日志。
