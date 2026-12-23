# CUDA backend（暂缓）

## 结论

当前先支持 OpenCL 和 Vulkan。CUDA 不引入 JCuda，也不引入重量级的 JavaCPP CUDA 预设。

## 方案研究

| 方案 | 结论 |
| --- | --- |
| JCuda | 更新节奏、ABI 兼容和长期维护不理想，不作为新依赖 |
| JavaCPP `cuda` presets | 能跑，但 native 体积、平台打包和构建链对轻量库偏重 |
| JNI + CUDA Runtime | 可行：C++ 桥接 + `nvcc`，每个平台一份 DLL/SO |
| JDK 22+ FFM + CUDA Driver API | 可行，但 JDK 21 的 FFM 仍是 preview；且仍需编译 PTX/cubin |

## 如果后续实现

建议最小范围：

- `grayscale` / `invert` / `sepia`
- 一个 `.cu` kernel 文件 + 一个 JNI 桥接文件
- Java 侧 `CudaAccelerator`，通过 `System.load` / 资源解压加载 native
- 构建脚本：
  - `build-windows.bat`：`vcvars64` → `javac -h` → `nvcc -shared` → 复制 DLL
  - `build-linux.sh`：`nvcc -shared -Xcompiler -fPIC` → `.so`
- 只发布独立 `pixforge-cuda-*-all.jar`，不进入核心 jar

未实现前，`backends/build.bat|sh` 不会尝试构建本目录。
