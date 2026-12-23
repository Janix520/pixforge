# Contributing

欢迎提交 issue / PR。提交前请先本地通过完整自检。

## 构建

```bash
mvn test                       # 编译 + JUnit + 78 项自检 + JaCoCo
mvn verify                     # 额外执行覆盖率门槛与 SpotBugs
mvn package -DskipTests=true
mvn javadoc:javadoc            # 生成 API 文档
```

Vector 路径（可选手动）：

```bash
java --add-modules jdk.incubator.vector \
  -cp "target/classes;target/test-classes" com.pixforge.SelfTest
# Linux/macOS 用 :
```

## 约定

- 核心运行时保持零第三方依赖；测试/示例同样尽量零依赖。
- 公开 API 统一放在 `Pix` / `Features` / `Draw`，内部算法类保持 package-private。
- 图像入参 `null` 返回 `null`，集合返回空集合；非法参数抛 `IllegalArgumentException`。
- 默认返回新图，不修改入参。
- 内部使用 `Pixels.of` / `Pixels.toImage`，避免逐像素 `getRGB/setRGB`。
- 热点循环优先按行/列并行；透明图需要走预乘 Alpha 路径。
- 新算法/新特征必须补自检：已知值、边界（1×1、空、非法参数）、随机 fuzz。
- 新增加速 kernel 时，在 `Accelerator` 增加 default 方法并在实现中回退 CPU。

## PR Checklist

- [ ] `mvn test` 通过（标量 + Vector）。
- [ ] 新 API 有 Javadoc 或文档更新（README/docs）。
- [ ] `CHANGELOG.md` 增加条目。
- [ ] 不引入 native/第三方运行时依赖。
- [ ] 性能敏感改动附上 1080p 前后对比。
