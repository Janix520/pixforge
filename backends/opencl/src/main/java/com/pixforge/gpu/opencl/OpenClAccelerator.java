package com.pixforge.gpu.opencl;

import com.pixforge.Accelerator;
import java.util.Set;
import org.jocl.CL;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_context;
import org.jocl.cl_device_id;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;
import org.jocl.cl_platform_id;
import org.jocl.cl_program;
import org.jocl.Pointer;

/**
 * OpenCL GPU 后端：灰度/反色/Sepia。需要系统安装 OpenCL loader 和厂商 ICD。
 * 通过 META-INF/services 注册；找不到 GPU 设备时 isAvailable() 返回 false。
 */
public final class OpenClAccelerator implements Accelerator {

    private static final String SOURCE = """
            __kernel void invert(__global const int* src, __global int* dst) {
                size_t i = get_global_id(0);
                uint p = (uint) src[i];
                dst[i] = (int) ((p & 0xFF000000u) | (~p & 0x00FFFFFFu));
            }
            __kernel void grayscale(__global const int* src, __global int* dst) {
                size_t i = get_global_id(0);
                uint p = (uint) src[i];
                uint r = (p >> 16) & 0xFFu;
                uint g = (p >> 8) & 0xFFu;
                uint b = p & 0xFFu;
                uint y = (r * 77u + g * 150u + b * 29u) >> 8;
                dst[i] = (int) ((p & 0xFF000000u) | (y << 16) | (y << 8) | y);
            }
            __kernel void sepia(__global const int* src, __global int* dst) {
                size_t i = get_global_id(0);
                uint p = (uint) src[i];
                uint r = (p >> 16) & 0xFFu;
                uint g = (p >> 8) & 0xFFu;
                uint b = p & 0xFFu;
                uint rr = min(255u, (100u * r + 196u * g + 48u * b) >> 8);
                uint gg = min(255u, (89u * r + 175u * g + 43u * b) >> 8);
                uint bb = min(255u, (69u * r + 136u * g + 33u * b) >> 8);
                dst[i] = (int) ((p & 0xFF000000u) | (rr << 16) | (gg << 8) | bb);
            }
            __kernel void convolve(__global const int* src, __global int* dst,
                                   __global const float* weights, int w, int h, int radius,
                                   float divisor, float bias) {
                int x = get_global_id(0), y = get_global_id(1);
                if (x >= w || y >= h) return;
                float r = 0.0f, g = 0.0f, b = 0.0f;
                int k = 0;
                for (int dy = -radius; dy <= radius; dy++) {
                    int sy = y + dy;
                    sy = sy < 0 ? 0 : (sy >= h ? h - 1 : sy);
                    for (int dx = -radius; dx <= radius; dx++) {
                        int sx = x + dx;
                        sx = sx < 0 ? 0 : (sx >= w ? w - 1 : sx);
                        uint p = (uint) src[sy * w + sx];
                        float kv = weights[k++];
                        r += (float) ((p >> 16) & 0xFFu) * kv;
                        g += (float) ((p >> 8) & 0xFFu) * kv;
                        b += (float) (p & 0xFFu) * kv;
                    }
                }
                uint a = (uint) src[y * w + x] & 0xFF000000u;
                int rr = (int) clamp(r / divisor + bias, 0.0f, 255.0f);
                int gg = (int) clamp(g / divisor + bias, 0.0f, 255.0f);
                int bb = (int) clamp(b / divisor + bias, 0.0f, 255.0f);
                dst[y * w + x] = (int) (a | (rr << 16) | (gg << 8) | bb);
            }
            """;

    private static final OpenClAccelerator INSTANCE = new OpenClAccelerator();

    private cl_context context;
    private cl_command_queue queue;
    private cl_program program;
    private cl_kernel invertKernel;
    private cl_kernel grayKernel;
    private cl_kernel sepiaKernel;
    private cl_kernel convolveKernel;
    private boolean ready;
    private boolean initialized;
    private String deviceName = "";

    public OpenClAccelerator() {
    }

    @Override
    public String name() {
        return "opencl";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public Set<String> capabilities() {
        return Set.of("grayscale", "invert", "sepia", "boxBlur", "gaussianBlur", "convolve");
    }

    @Override
    public java.awt.image.BufferedImage boxBlur(java.awt.image.BufferedImage img, int radius) {
        if (img == null || radius < 1 || radius > 32 || img.getColorModel().hasAlpha()) {
            return null;
        }
        int size = 2 * radius + 1;
        float[] kernel = new float[size * size];
        java.util.Arrays.fill(kernel, 1.0f / kernel.length);
        return convolveImage(img, kernel, size, 1.0, 0.0);
    }

    @Override
    public java.awt.image.BufferedImage gaussianBlur(java.awt.image.BufferedImage img,
                                                     double sigma) {
        if (img == null || !Double.isFinite(sigma) || sigma <= 0
                || img.getColorModel().hasAlpha()) {
            return null;
        }
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        if (radius > 32) {
            return null;
        }
        int size = 2 * radius + 1;
        float[] kernel = new float[size * size];
        double sum = 0;
        for (int y = -radius; y <= radius; y++) {
            for (int x = -radius; x <= radius; x++) {
                double v = Math.exp(-(x * x + y * y) / (2 * sigma * sigma));
                kernel[(y + radius) * size + x + radius] = (float) v;
                sum += v;
            }
        }
        for (int i = 0; i < kernel.length; i++) {
            kernel[i] /= (float) sum;
        }
        return convolveImage(img, kernel, size, 1.0, 0.0);
    }

    @Override
    public java.awt.image.BufferedImage convolve(java.awt.image.BufferedImage img,
                                                 float[] kernel, int size,
                                                 double divisor, double bias) {
        if (img == null || kernel == null || img.getColorModel().hasAlpha()) {
            return null;
        }
        return convolveImage(img, kernel, size, divisor, bias);
    }

    @Override
    public synchronized boolean isAvailable() {
        // 默认 auto 不自动选 GPU（点运算上传/下载通常不划算）；显式指定或 gpu.auto=true 才启用。
        String mode = System.getProperty("pixforge.accelerator", "auto");
        if (!"opencl".equalsIgnoreCase(mode) && !Boolean.getBoolean("pixforge.gpu.auto")) {
            return false;
        }
        init();
        return ready;
    }

    @Override
    public int[] grayscale(int[] argb) {
        return run(grayKernel, argb);
    }

    @Override
    public int[] invert(int[] argb) {
        return run(invertKernel, argb);
    }

    @Override
    public int[] sepia(int[] argb) {
        return run(sepiaKernel, argb);
    }

    private synchronized java.awt.image.BufferedImage convolveImage(
            java.awt.image.BufferedImage img, float[] kernel, int size,
            double divisor, double bias) {
        if (!ready || convolveKernel == null || size < 1 || size % 2 == 0
                || kernel.length != size * size
                || !Double.isFinite(divisor) || divisor == 0 || !Double.isFinite(bias)) {
            return null;
        }
        int w = img.getWidth(), h = img.getHeight();
        int[] src = img.getRGB(0, 0, w, h, null, 0, w);
        int[] dst = new int[w * h];
        cl_mem in = null, out = null, weights = null;
        try {
            in = CL.clCreateBuffer(context, CL.CL_MEM_READ_ONLY | CL.CL_MEM_COPY_HOST_PTR,
                    (long) Sizeof.cl_int * src.length, Pointer.to(src), null);
            out = CL.clCreateBuffer(context, CL.CL_MEM_WRITE_ONLY,
                    (long) Sizeof.cl_int * dst.length, null, null);
            weights = CL.clCreateBuffer(context, CL.CL_MEM_READ_ONLY | CL.CL_MEM_COPY_HOST_PTR,
                    (long) Sizeof.cl_float * kernel.length, Pointer.to(kernel), null);
            CL.clSetKernelArg(convolveKernel, 0, Sizeof.cl_mem, Pointer.to(in));
            CL.clSetKernelArg(convolveKernel, 1, Sizeof.cl_mem, Pointer.to(out));
            CL.clSetKernelArg(convolveKernel, 2, Sizeof.cl_mem, Pointer.to(weights));
            CL.clSetKernelArg(convolveKernel, 3, Sizeof.cl_int, Pointer.to(new int[]{w}));
            CL.clSetKernelArg(convolveKernel, 4, Sizeof.cl_int, Pointer.to(new int[]{h}));
            CL.clSetKernelArg(convolveKernel, 5, Sizeof.cl_int, Pointer.to(new int[]{size / 2}));
            CL.clSetKernelArg(convolveKernel, 6, Sizeof.cl_float,
                    Pointer.to(new float[]{(float) divisor}));
            CL.clSetKernelArg(convolveKernel, 7, Sizeof.cl_float,
                    Pointer.to(new float[]{(float) bias}));
            CL.clEnqueueNDRangeKernel(queue, convolveKernel, 2, null,
                    new long[]{w, h}, null, 0, null, null);
            CL.clEnqueueReadBuffer(queue, out, CL.CL_TRUE, 0,
                    (long) Sizeof.cl_int * dst.length, Pointer.to(dst), 0, null, null);
            java.awt.image.BufferedImage result = new java.awt.image.BufferedImage(
                    w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            result.setRGB(0, 0, w, h, dst, 0, w);
            return result;
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (in != null) {
                CL.clReleaseMemObject(in);
            }
            if (out != null) {
                CL.clReleaseMemObject(out);
            }
            if (weights != null) {
                CL.clReleaseMemObject(weights);
            }
        }
    }

    private synchronized int[] run(cl_kernel kernel, int[] src) {
        if (!ready || kernel == null || src == null || src.length == 0) {
            return null;
        }
        int n = src.length;
        cl_mem in = null, out = null;
        try {
            in = CL.clCreateBuffer(context, CL.CL_MEM_READ_ONLY | CL.CL_MEM_COPY_HOST_PTR,
                    (long) Sizeof.cl_int * n, Pointer.to(src), null);
            out = CL.clCreateBuffer(context, CL.CL_MEM_WRITE_ONLY,
                    (long) Sizeof.cl_int * n, null, null);
            CL.clSetKernelArg(kernel, 0, Sizeof.cl_mem, Pointer.to(in));
            CL.clSetKernelArg(kernel, 1, Sizeof.cl_mem, Pointer.to(out));
            CL.clEnqueueNDRangeKernel(queue, kernel, 1, null,
                    new long[]{n}, null, 0, null, null);
            int[] dst = new int[n];
            CL.clEnqueueReadBuffer(queue, out, CL.CL_TRUE, 0,
                    (long) Sizeof.cl_int * n, Pointer.to(dst), 0, null, null);
            return dst;
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (in != null) {
                CL.clReleaseMemObject(in);
            }
            if (out != null) {
                CL.clReleaseMemObject(out);
            }
        }
    }

    private synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            CL.setExceptionsEnabled(true);
            cl_platform_id platform = null;
            cl_device_id device = null;
            int[] count = new int[1];
            CL.clGetPlatformIDs(0, null, count);
            if (count[0] <= 0) {
                return;
            }
            cl_platform_id[] platforms = new cl_platform_id[count[0]];
            CL.clGetPlatformIDs(platforms.length, platforms, null);
            outer:
            for (cl_platform_id p : platforms) {
                int[] n = new int[1];
                CL.clGetDeviceIDs(p, CL.CL_DEVICE_TYPE_GPU, 0, null, n);
                if (n[0] <= 0) {
                    continue;
                }
                cl_device_id[] devices = new cl_device_id[n[0]];
                CL.clGetDeviceIDs(p, CL.CL_DEVICE_TYPE_GPU, devices.length, devices, null);
                platform = p;
                device = devices[0];
                break outer;
            }
            if (device == null) {
                return;
            }
            byte[] nameBytes = new byte[256];
            CL.clGetDeviceInfo(device, CL.CL_DEVICE_NAME, nameBytes.length,
                    Pointer.to(nameBytes), null);
            deviceName = new String(nameBytes, java.nio.charset.StandardCharsets.UTF_8)
                    .trim().replace("\0", "");
            context = CL.clCreateContext(null, 1, new cl_device_id[]{device},
                    null, null, null);
            queue = CL.clCreateCommandQueue(context, device, 0, null);
            program = CL.clCreateProgramWithSource(context, 1, new String[]{SOURCE}, null, null);
            CL.clBuildProgram(program, 0, null, "-cl-std=CL1.2", null, null);
            invertKernel = CL.clCreateKernel(program, "invert", null);
            grayKernel = CL.clCreateKernel(program, "grayscale", null);
            sepiaKernel = CL.clCreateKernel(program, "sepia", null);
            convolveKernel = CL.clCreateKernel(program, "convolve", null);
            ready = true;
            Runtime.getRuntime().addShutdownHook(new Thread(this::release, "pixforge-opencl-shutdown"));
        } catch (Throwable t) {
            ready = false;
            if (Boolean.getBoolean("pixforge.gpu.debug")) {
                System.err.println("[pixforge-opencl] unavailable: " + t);
            }
        }
    }

    private synchronized void release() {
        ready = false;
        if (invertKernel != null) {
            CL.clReleaseKernel(invertKernel);
        }
        if (grayKernel != null) {
            CL.clReleaseKernel(grayKernel);
        }
        if (sepiaKernel != null) {
            CL.clReleaseKernel(sepiaKernel);
        }
        if (convolveKernel != null) {
            CL.clReleaseKernel(convolveKernel);
        }
        if (program != null) {
            CL.clReleaseProgram(program);
        }
        if (queue != null) {
            CL.clReleaseCommandQueue(queue);
        }
        if (context != null) {
            CL.clReleaseContext(context);
        }
    }

    public String deviceName() {
        return deviceName;
    }

    public static OpenClAccelerator instance() {
        return INSTANCE;
    }
}
