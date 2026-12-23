# NOTICE

PixForge
Copyright 2026 ZJ

Licensed under the Apache License, Version 2.0.

PixForge 的算法实现参考了以下公开项目/资料，但代码为项目内独立重写，
未直接复制其源码：

- **binarizer**（Chan Chung Kwong）：Otsu/Sauvola/Niblack/Bernsen 自适应阈值思路。
- **filterIt**：均值/中值/最值/众数滤波、形态学、旋转、仿射、算术/位运算思路。
- **yishape-math**：GLCM、颜色/形状/统计/直方图/频域/小波特征分类思路。
- **C-OCR**：HOG/HSV/LBP/RGB 特征与空间金字塔思路。
- **AI-Police imageop/image2d**：Letterbox、标注、图像查看器、直方图预览思路。
- **ImageAlgorithm**：马赛克、加盐、整体透明度、RGB/HSV 调整、比例灰度、局部色差分布思路。

经典算法来源包括但不限于：

- Otsu (1979), Sauvola & Pietikäinen (2000), Niblack (1986), Bernsen (1986)
- Canny (1986), Sobel/Prewitt/Laplacian
- Zhang & Suen (1984) 细化
- Dalal & Triggs (2005) HOG
- Ojala et al. (2002) LBP
- Haralick et al. (1973) GLCM
- Rosten & Drummond (2006) FAST
- Rublee et al. (2011) ORB / BRIEF
- Lowe (2004) SIFT
- Bay et al. (2006) SURF
- Douglas & Peucker (1973)
- Delaunay / Bowyer-Watson
- Wang et al. (2004) SSIM

这些名称/论文版权归原作者所有。PixForge 不包含 OpenCV、CUDA、OpenCL 或 Vulkan
运行时；相关后端需由用户以独立 jar 形式实现并通过 `Accelerator` SPI 注册。
