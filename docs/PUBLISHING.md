# 开源发布清单

## 1. 许可证

已采用 **Apache License 2.0**（见仓库根目录 `LICENSE`），并已更新
`pom.xml` 的 `<licenses>` 与 README 的 License 段。

## 2. 仓库元数据

- 仓库名建议：`pixforge` 或 `pixforge-java`。
- 描述：`Pure-Java image processing & feature extraction for BufferedImage — zero runtime dependencies.`
- Topics：`java`, `image-processing`, `bufferedimage`, `image-features`, `computer-vision`, `hog`, `lbp`, `opencv-alternative`。
- `pom.xml` 建议补充：`<url>`、`<scm>`、`<developers>`、`<licenses>`。
- 确认 `groupId` / `artifactId` / 版本号符合长期计划。

## 3. 构建与 CI

- 已提供 `.github/workflows/build.yml`：
  - Temurin JDK 21
  - `mvn -B verify`（78 项自检 + JUnit + JaCoCo ≥70% + Checkstyle + SpotBugs）
  - Vector 路径自检
  - 生成 `showcase.png` 与 JaCoCo 报告并上传 artifact
- 如需发布到 Maven Central：配置 `distributionManagement`、GPG 签名、sources/javadoc jar。
- 本地验证：

```bash
mvn -B verify
mvn -B package -DskipTests=true
mvn javadoc:javadoc
```

## 4. 文档与截图

- README 首屏：一句话定位、核心代码示例、支持矩阵、构建命令、性能表、文档链接。
- `docs/images/showcase.png` 与 `docs/images/demo.png` 已生成并在 README 引用；发布前重新生成即可。
- 确保 `docs/API.md`、`docs/ALGORITHMS.md`、`docs/PERFORMANCE.md`、
  `docs/ARCHITECTURE.md` 与当前代码一致。
- 在 README 中明确：纯 Java、零运行时依赖、可选 Vector、GPU 通过 SPI。

## 5. 发布物

- `target/pixforge-<version>.jar`：核心库（不含 `com.pixforge.demo`）
- `target/pixforge-<version>-demo.jar`：可直接 `java -jar` 运行的 Swing Demo
- sources jar（`maven-source-plugin` 已配置）
- javadoc jar（`mvn javadoc:jar`）
- 可选：`gh release create v<version> ...`

## 6. 合规

- 保留 `NOTICE.md` 的算法来源说明。
- 不把 OpenCV/FFmpeg 等 native 二进制打包进主 jar。
- 若未来引入第三方代码，逐项记录许可证到 `NOTICE.md`。
- 不提交测试图片的隐私/版权风险素材；Showcase 使用合成图。

## 7. 发布前最终检查

- [x] 选定 Apache-2.0 并添加 LICENSE。
- [ ] `mvn verify` 标量 + Vector 全通过，JaCoCo/SpotBugs 门禁通过。
- [ ] README 中 API/测试数量/性能数字与当前版本一致。
- [ ] 示例截图已更新。
- [ ] 版本号、CHANGELOG 日期正确。
- [ ] 不含本地绝对路径、密钥、内部链接。
