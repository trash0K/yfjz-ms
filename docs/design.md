# 项目设计文档

## 总体结构

系统由四层组成：

1. CLI：`store`、`fetch`、`stats`、`gc`、`metrics`。
2. CDC 分块器：按文件内容决定块边界。
3. 内容寻址块存储：块文件按 SHA-256 写入 `blocks/前2位/再2位/hash`。
4. SQLite 元数据：保存块索引、根哈希、文件清单、引用计数和指标计数器。

代码按 Java 包分层：

```text
cli        命令行入口
cdc        CDC 可变分块
storage    ObjectStore 接口与 LocalBlockStore 本地块存储
metadata   SQLite 元数据访问
engine     去重存储编排
gc         孤立块垃圾回收
cache      LRU 读缓存
model      manifest、统计和返回值模型
```

## CDC 分块策略

分块器使用滚动哈希近似 Rabin-Karp：

- 滑动窗口：48 字节。
- 最小块：8KB。
- 期望平均块：64KB。
- 最大块：256KB。
- 边界条件：块大小达到最小值后，若 `(rollingHash & 0xffff) == 0`，则切块；若达到最大块大小则强制切块。

因此在文件前部插入或修改少量字节时，边界会在短距离内重新同步，不会像固定 64KB 分块那样导致后续全部块错位。

## 哈希和根对象

每个数据块计算 SHA-256：

```text
chunkHash = SHA256(chunkBytes)
```

文件根哈希类似 Git Tree Hash，对有序 manifest 计算：

```text
rootHash = SHA256(chunkHash:size\n chunkHash:size\n ...)
```

`rootHash` 唯一表示一个文件版本。恢复文件时按 manifest 顺序拼接所有块。

## SQLite 表结构

`chunks`

- `hash`：块 SHA-256，主键。
- `size`：块大小。
- `ref_count`：被多少个 root manifest 引用。
- `path`：块文件相对仓库路径。
- `created_at`：创建时间。

`roots`

- `root_hash`：文件版本根哈希，主键。
- `file_size`：原文件大小。
- `chunk_count`：块数量。
- `created_at`：存储时间。

`manifest_chunks`

- `root_hash`：所属文件版本。
- `position`：块序号。
- `chunk_hash`：块哈希。
- `size`：块大小。

`counters`

- Prometheus 风格指标计数器。

## store 流程

1. 流式读取输入文件，不一次性加载大文件。
2. CDC 分块器输出一个块。
3. 计算块 SHA-256。
4. 查询 `chunks` 表：若已存在，仅复用；若不存在，写入块文件并插入元数据。
5. 生成 manifest，并计算 root hash。
6. 若 root 不存在，写入 `roots`、`manifest_chunks`，并增加块引用计数。
7. 输出 root hash、块数、新增块数和实际上传字节数。

## fetch 流程

1. 根据 root hash 查询 manifest。
2. 按 `position` 顺序读取块。
3. 从 LRU 缓存命中则直接写出；未命中则从块目录读取。
4. 每个块读取后重新计算 SHA-256，校验内容未损坏。
5. 顺序写入输出文件，恢复完整原文件。

## stats 流程

`stats <file-path>` 会对目标文件重新 CDC 分块，计算这些块已有多少存在于全局块表中，并输出：

- 当前文件块数量。
- 可复用块数量和字节数。
- 当前文件可复用率。
- 全局逻辑大小：所有 root 文件版本大小之和。
- 全局物理大小：唯一块大小之和。
- 全局去重率。

## 垃圾回收

`gc` 删除 `ref_count=0` 的块文件和对应元数据。当前 CLI 没有暴露删除 root 的命令，因此正常使用下不会产生很多孤立块；如果后续增加 `delete <root>`，只需删除 manifest 并递减引用计数，GC 即可清理孤立块。

## 块缓存

读取时使用进程内 LRU 缓存，默认缓存 64 个块，可通过：

```powershell
-Dcdc.cache.blocks=128
```

调整。缓存特别适合多次读取大文件头部或相邻版本共享块的场景。

## Prometheus 指标

`metrics` 命令输出 Prometheus text format，例如：

```text
cdc_logical_bytes 2147483648
cdc_physical_bytes 1078...
cdc_store_operations_total 2
```

如果需要真正 HTTP `/metrics`，可以在此基础上增加 JDK 内置 `HttpServer`，周期性调用同一套 `metrics()` 方法。

## 远端对象存储扩展

当前实现使用本地文件系统作为块对象存储。工程上可将 `blockPath/read/write/delete` 抽象为 `BlockStore` 接口：

- `LocalBlockStore`：当前目录实现。
- `S3CompatibleBlockStore`：对接 MinIO、OSS、RustFS 等 S3 兼容对象存储。

元数据仍保留在 SQLite 或替换为服务端数据库。块 key 可以继续使用 `sha256`，天然满足对象存储的幂等写入和内容寻址。
