# 1GB CLI 运行结果展示

本文记录一次真实的 1GB 去重存储实验。实验步骤为：

1. 生成 1GB 随机文件 `large-v1.bin`。
2. 复制为 `large-v2.bin`。
3. 在第二个文件中间修改 100 字节。
4. 分别存储两个版本。
5. 对比全量复制与去重仓库占用空间。
6. 根据第二个版本的 root hash 恢复文件，并用 SHA-256 校验。

## 1. 构建项目

```powershell
mvn "-Dmaven.repo.local=.m2/repository" "-DskipTests" package
```

结果：

```text
BUILD SUCCESS
```

## 2. 执行 1GB 效率测试

```powershell
.\scripts\benchmark.ps1 -WorkDir bench-work-1gb
```

脚本首先生成 1GB 文件，并在第二个版本中修改 100 字节：

```text
Generating 1073741824 bytes...
Modifying 100 bytes in the middle...
```

## 3. 存储第一个 1GB 版本

```text
root=2fe348a88e0d399862d094323919b997bbc5816efb8894ec0843e513dd3860af
fileBytes=1073741824
chunks=14703
newChunks=14703
uploadedBytes=1073741824
```

说明：

- 文件大小为 `1073741824` 字节，即 1GB。
- CDC 可变分块后得到 `14703` 个块。
- 第一次存储没有可复用块，因此 `newChunks=14703`。
- 第一次实际写入 `1073741824` 字节，等于完整 1GB。

## 4. 存储修改 100 字节后的第二个 1GB 版本

```text
root=9283e7e5934a365905c436feaa9539f876ec362a2b6fda9487c5f0acf4add5db
fileBytes=1073741824
chunks=14703
newChunks=1
uploadedBytes=118179
```

说明：

- 第二个文件仍然是 1GB。
- 只修改了 100 字节后，CDC 分块仍得到 `14703` 个块。
- 由于大部分内容没有变化，第二次只新增 `1` 个块。
- 第二次实际新增写入只有 `118179` 字节，约 115KB。

这说明系统没有重复保存整个 1GB 文件，而是只保存了变化附近的新块。

## 5. 去重统计

```text
fileBytes=1073741824
fileChunks=14703
reusableChunks=14703
reusableBytes=1073741824
fileReuseRate=100.00%
globalLogicalBytes=2147483648
globalPhysicalBytes=1073860003
globalChunks=14704
globalDedupRate=49.99%
```

说明：

- 逻辑上存储了两个 1GB 文件版本：`globalLogicalBytes=2147483648`。
- 实际唯一块占用约 1.0001GB：`globalPhysicalBytes=1073860003`。
- 两个版本合计只有 `14704` 个唯一块。
- 第一个版本有 `14703` 个块，第二个版本只多出 `1` 个唯一块。
- 全局去重率为 `49.99%`。

## 6. 与全量复制对比

```text
fullCopyBytes=2147483648
dedupRepoBytes=1085058467
savedPercent=49.47%
```

说明：

- 如果全量复制两个版本，需要 `2147483648` 字节，约 2GB。
- 去重仓库实际占用 `1085058467` 字节，约 1.01GB。
- 节省空间约 `49.47%`。

## 7. 根据 root hash 恢复第二个版本

```powershell
java "-Dcdc.repo=bench-work-1gb\.cdc-store" -jar target\cdc-dedup-store-1.0.0.jar fetch 9283e7e5934a365905c436feaa9539f876ec362a2b6fda9487c5f0acf4add5db bench-work-1gb\restored-v2.bin
```

结果：

```text
restored=bench-work-1gb\restored-v2.bin
```

## 8. SHA-256 恢复校验

```powershell
Get-FileHash bench-work-1gb\large-v2.bin -Algorithm SHA256
Get-FileHash bench-work-1gb\restored-v2.bin -Algorithm SHA256
```

结果：

```text
large-v2.bin    SHA256  5AB02462E37CB47CB6AC7432A7A992921A70B26E7B25EB6023D7F55E8BC3B7D3
restored-v2.bin SHA256  5AB02462E37CB47CB6AC7432A7A992921A70B26E7B25EB6023D7F55E8BC3B7D3
```

两个 SHA-256 完全一致，证明恢复出的文件与原始第二个版本字节级完全相同。

## 9. Prometheus 指标输出

```powershell
java "-Dcdc.repo=bench-work-1gb\.cdc-store" -jar target\cdc-dedup-store-1.0.0.jar metrics
```

结果：

```text
# TYPE cdc_logical_bytes gauge
cdc_logical_bytes 2147483648
# TYPE cdc_physical_bytes gauge
cdc_physical_bytes 1073860003
# TYPE cdc_chunks gauge
cdc_chunks 14704
# TYPE cdc_fetch_bytes_total counter
cdc_fetch_bytes_total 1.073741824E9
# TYPE cdc_fetch_operations_total counter
cdc_fetch_operations_total 1.0
# TYPE cdc_fetch_seconds_total counter
cdc_fetch_seconds_total 148.9209255
# TYPE cdc_store_chunks_total counter
cdc_store_chunks_total 29406.0
# TYPE cdc_store_logical_bytes_total counter
cdc_store_logical_bytes_total 2.147483648E9
# TYPE cdc_store_operations_total counter
cdc_store_operations_total 2.0
# TYPE cdc_store_seconds_total counter
cdc_store_seconds_total 53.7226336
# TYPE cdc_store_uploaded_bytes_total counter
cdc_store_uploaded_bytes_total 1.073860003E9
```

## 10. 结论

本次 1GB 实验验证了：

- 系统支持基于 CDC 的可变分块。
- 系统使用 SHA-256 内容寻址存储唯一块。
- 两个 1GB 文件版本只差 100 字节时，第二次只新增 1 个块。
- 第二次新增写入约 115KB，而不是重新写入完整 1GB。
- 两个版本逻辑大小约 2GB，实际去重仓库约 1.01GB。
- 根据 root hash 可以完整恢复文件。
- 恢复文件 SHA-256 与原文件完全一致。
- CLI 和 Prometheus 风格指标均可正常展示。

Java 25 运行时会输出 SQLite JDBC native loader 的 restricted method warning，该警告不影响程序正确性。
