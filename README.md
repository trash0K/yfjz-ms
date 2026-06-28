# CDC Dedup Store

面向大文件的 Java 去重存储后端，使用 Content-Defined Chunking 切分文件，并用 SHA-256 内容寻址保存块数据。

## 项目结构

```text
src/main/java/edu/demo/cdcstore/
├── cli/        # CLI 入口
├── cdc/        # Content-Defined Chunking 分块器
├── storage/    # 内容寻址块存储接口和本地实现
├── metadata/   # SQLite 元数据
├── engine/     # store/fetch/stats 编排层
├── gc/         # 垃圾回收
├── cache/      # LRU 块缓存
└── model/      # 结果和元数据模型
```

## 构建

```powershell
mvn package
```

## CLI

```powershell
java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar store <file-path>
java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar fetch <root-hash> <output-path>
java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar stats <file-path>
java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar gc
java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar metrics
```

块缓存大小可通过 `-Dcdc.cache.blocks=64` 调整。

## 1GB 验证脚本

```powershell
.\scripts\benchmark.ps1
```

脚本会生成 1GB 文件，复制为第二个版本并在中间修改 100 字节，然后分别存储两个版本，最后输出全量复制大小、去重仓库大小和节省比例。也可以用较小文件快速检查：

```powershell
.\scripts\benchmark.ps1 -SizeBytes 64MB
```

详细设计见 [docs/design.md](docs/design.md)。
