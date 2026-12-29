# 食品日期核验 · Android 0.2.0

## 安装与首次核验

在 Android 8.0 及以上设备上打开本地 `release/DateCheck-0.2.0.apk`。适配 arm64-v8a、armeabi-v7a 和 x86_64。安装包内含企业产品目录，限内部测试。模型已内置，应用不请求联网权限。

1. 在「产品」中按名称和规格选择产品。新装预置 40 条档案，按 30、35、40、45、60、90 天及年/月待核算分为 7 组。4 条年/月记录保留原文，不换算成固定天数。
2. 先核实现场规则。在「设置」修改默认扣减，或在分组、产品中设置自定义扣减。产品优先于分组，分组优先于软件默认。保质期按千百十个位滑动选择 1 至 9999 天，扣减用个位选择 0 至 9 天，且不可超过保质期。
3. 回到「核验」，如有工单可填写生产日。每次拍一个瓶盖或从相册选一张。拍侧面时将两行数字放在正中，留出两端，避开反光。读到无前缀双日期时，请核对产品的喷码模板和两行顺序。
4. 对照照片查看生产日期、实印到期日、应印到期日和差异。未填工单时无法核对生产日是否与实际生产批次一致。日期不清或需核实包装信息时，请重拍或进入「包装人工复核」。程序仅辅助核查日期，不能代替整包装合规审查。
5. 在「记录」按产品、日期或结论检索。在「设置」可选择是否保存照片缩略图。

**企业喷码公式**为生产日期加保质期天数再减扣减天数，按自然日跨月、跨年和闰日计算。默认扣减 2 天。工作簿照片推算的结果均与扣 1 天吻合。例如 2026-12-26 生产、保质期 35 天，扣 1 天应印 2027-01-29，扣 2 天应印 2027-01-28。请按实际批准的企业规则设置。程序不会根据识别结果自行更改规则。

## 更新和数据保留

- 更新前建议在「设置 → 导出设置」保存 JSON 备份。新版本直接覆盖安装，不卸载、不清除应用数据。「恢复备份」会在确认后替换产品、分组和偏好。历史记录保存在本机数据库中，不随设置文件导出。
- 安装包的目录只在首次启动初始化。此后读取应用私有目录中的 `products.json`。修改时先验证，再通过临时文件替换。升级数据格式前备份原文件，档案无法解析时禁止覆盖。历史记录独立存储。
- 发布更新时保持包名 `cn.datecheck.app` 和原签名，递增 `AndroidManifest.xml` 中的 versionCode，更新 versionName。若修改数据结构，同时添加版本迁移和升级回归用例。
- **请单独加密备份项目根目录的 `.signing` 文件夹**，其中的签名文件和密码文件都需要保留。不要上传仓库或随 APK 转发。后续构建不重新生成签名。

## 本机重新构建

在项目根目录运行 PowerShell。已有模型和产品目录时只需要执行最后一行。

```powershell
python -X utf8 procedure/android/seed.py '产品瓶盖喷码信息表(1).xlsx'
$env:PYTHONPATH="$PWD\.build\p2o202;$PWD\procedure\.venv\Lib\site-packages"
& .build/convert/Scripts/python.exe -X utf8 procedure/android/convert_models.py
& ./procedure/android/build.ps1
```

- `seed.py` 从原表提取产品档案。模型转换使用电脑端 PP-OCRv5 移动检测和英文识别模型、PaddlePaddle 3.1.1、paddle2onnx 2.0.2rc3 和 ONNX Runtime。转换输出位于 `assets`，请同时保留模型和运行库的许可文件。
- 本机编译使用 JBR、Android SDK 35 和 ONNX Runtime Android 1.23.2。可用 `-Jdk` 指定 JDK 路径。脚本从 `.build/sdk/android-15` 读取 Build Tools，从 `.build/sdk/android-35` 读取 android.jar，从 `.build/sdk/ort` 读取解压后的 AAR。私有原表、密钥、SDK 和模型未纳入仓库，单独克隆源码无法直接构建此内部版本。
- 签名脚本在验证签名后才复制 APK 到 `release`。用于模拟升级的 `-UpgradeFixture` 只为本版生成低版本号测试包，不分发。
- `tests/RulesTest.java` 校验日历与喷码规则，`tests/UpgradeTest.java` 校验配置迁移和故障保护。两者在桌面 JVM 运行。完整图片回归还需要本地 `procedure/results/workbook-audit/originals/image1.png` 至 `image23.png`。
- 构建应用后执行 `./procedure/android/tests/device-test.ps1`。在专用模拟器依次安装正式包和 `.build/device-test.apk`，运行 `adb shell am instrument -w cn.datecheck.regression/cn.datecheck.app.DeviceTest`。核对升级前后的配置摘要以及 23 张的逐图结果。测试 APK 包含照片，只限内部测试。
