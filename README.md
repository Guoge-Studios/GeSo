# 鸽搜 GeSo

鸽搜是 Android 本地搜题应用。导入自己的题库后，输入题干或关键词，答案按匹配度排列。支持 Android 8.0（API 26）及以上。

## 导入题库

在「题库」中选择「导入文件」。文件使用 UTF-8，可带 BOM。每个文件最多 16 MiB、50,000 道题。应用可保存多个题库，共计最多 100,000 道题，所有题干的总长度最多 500 万字符。单条题干最多 2,000 字符，答案最多 20,000 字符。格式错误会拒绝整个文件，并显示错误信息。完全相同的题干和答案在同一题库内合并，来自不同题库的匹配项会分别展示。

**JSON**（`.json`）使用对象数组，字段值为字符串。

```json
[
  {"question": "地球的天然卫星是什么？", "answer": "月球"}
]
```

**CSV**（`.csv`）第一行是表头，支持双引号转义、带逗号或换行的字段。

```csv
question,answer
地球的天然卫星是什么？,月球
```

**TXT**（`.txt`）每行一题，题干和答案用一个实际的制表符分隔。

```text
地球的天然卫星是什么？	月球
```

## 搜索

结果页显示本次查询与排序耗时。在「设置」中可以逐项显示、隐藏或调整答案卡片组件顺序，切换答案显示方式和卡片样式，并实时预览。外观支持浅色、深色及跟随系统。「关于鸽搜」提供版本检查和 Releases 下载入口。

题库文件解析后会先显示题型和数量预览。确认导入前可修改名称并添加标签，已导入的题库也可编辑名称和标签，或在确认后删除。

输入完整题干或关键词。搜索忽略大小写、全半角、部分标点和空格，优先展示规范化后的完全匹配，再根据题干覆盖率和相似度排序，最多展示 50 项。首版使用手动输入。题库和匹配均保存在设备端。

## 构建与版本

使用 JDK 17、Android SDK 36 和 Build Tools 35.0.0。

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 使用 `gradlew.bat`。调试 APK 位于 `app/build/outputs/apk/debug/`。GitHub Actions 在提交和拉取请求上运行同样的检查并上传调试 APK。标签 `vX.Y.Z` 必须与 `gradle.properties` 中的版本号一致，每次发版同时递增 `geso.versionCode`。

版本标签构建会用仓库 Actions Secrets `GESO_KEYSTORE_BASE64`、`GESO_KEYSTORE_PASSWORD`、`GESO_KEY_ALIAS`、`GESO_KEY_PASSWORD` 签名。签名验证通过后自动发布 GitHub Release，附可安装 APK 和 SHA-256 校验文件。后续版本沿用同一签名密钥。

`BankTest.largeBankSearchTiming` 输出 50,000 道合成题的预热 JVM 查询延迟 p50 和 p95，计时范围为搜索与排序。

## 题库模板

JSON、CSV 和 TXT 各提供一个混合题型模板，包含简答、单选、多选和填空题。选择题答案填写选项字母，多选答案用逗号分隔。填空题可用 `____` 或 `（ ）` 自动识别，也可使用 `type: "fill_blank"` 明确标记。以下 UTF-8 模板均可直接导入：

- [JSON 混合题型模板](题库模板/JSON.json)
- [CSV 混合题型模板](题库模板/CSV.csv)
- [TXT 混合题型模板](题库模板/TXT.txt)

