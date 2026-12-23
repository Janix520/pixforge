package com.pixforge.gpu.vulkan;

import com.pixforge.Accelerator;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.Set;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VkApplicationInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferAllocateInfo;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkCommandPoolCreateInfo;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkDeviceCreateInfo;
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import org.lwjgl.vulkan.VkInstance;
import org.lwjgl.vulkan.VkInstanceCreateInfo;
import org.lwjgl.vulkan.VkMemoryAllocateInfo;
import org.lwjgl.vulkan.VkMemoryBarrier;
import org.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.lwjgl.vulkan.VkQueue;
import org.lwjgl.vulkan.VkQueueFamilyProperties;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkSubmitInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.util.shaderc.Shaderc.*;

/**
 * Vulkan 计算后端：灰度/反色/Sepia。需要系统 Vulkan loader + GPU ICD。
 * 不随核心分发；找不到 Vulkan 设备时 isAvailable() 返回 false。
 */
public final class VulkanAccelerator implements Accelerator {

    private static final int WORKGROUP = 256;
    private static final String[] SHADERS = {
            """
            #version 450
            layout(local_size_x = 256) in;
            layout(binding = 0) readonly buffer Src { uint src[]; };
            layout(binding = 1) writeonly buffer Dst { uint dst[]; };
            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= src.length()) return;
                uint p = src[i];
                dst[i] = (p & 0xFF000000u) | (~p & 0x00FFFFFFu);
            }
            """,
            """
            #version 450
            layout(local_size_x = 256) in;
            layout(binding = 0) readonly buffer Src { uint src[]; };
            layout(binding = 1) writeonly buffer Dst { uint dst[]; };
            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= src.length()) return;
                uint p = src[i];
                uint r = (p >> 16) & 0xFFu;
                uint g = (p >> 8) & 0xFFu;
                uint b = p & 0xFFu;
                uint y = (r * 77u + g * 150u + b * 29u) >> 8;
                dst[i] = (p & 0xFF000000u) | (y << 16) | (y << 8) | y;
            }
            """,
            """
            #version 450
            layout(local_size_x = 256) in;
            layout(binding = 0) readonly buffer Src { uint src[]; };
            layout(binding = 1) writeonly buffer Dst { uint dst[]; };
            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= src.length()) return;
                uint p = src[i];
                uint r = (p >> 16) & 0xFFu;
                uint g = (p >> 8) & 0xFFu;
                uint b = p & 0xFFu;
                uint rr = min(255u, (100u * r + 196u * g + 48u * b) >> 8);
                uint gg = min(255u, (89u * r + 175u * g + 43u * b) >> 8);
                uint bb = min(255u, (69u * r + 136u * g + 33u * b) >> 8);
                dst[i] = (p & 0xFF000000u) | (rr << 16) | (gg << 8) | bb;
            }
            """,
            """
            #version 450
            layout(local_size_x = 16, local_size_y = 16) in;
            layout(binding = 0) readonly buffer Src { uint src[]; };
            layout(binding = 1) writeonly buffer Dst { uint dst[]; };
            layout(binding = 2) readonly buffer W { float weights[]; };
            layout(push_constant) uniform Params {
                int w; int h; int radius; float divisor; float bias;
            } p;
            void main() {
                int x = int(gl_GlobalInvocationID.x);
                int y = int(gl_GlobalInvocationID.y);
                if (x >= p.w || y >= p.h) return;
                float r = 0.0, g = 0.0, b = 0.0;
                int k = 0;
                for (int dy = -p.radius; dy <= p.radius; dy++) {
                    int sy = clamp(y + dy, 0, p.h - 1);
                    for (int dx = -p.radius; dx <= p.radius; dx++) {
                        int sx = clamp(x + dx, 0, p.w - 1);
                        uint px = src[sy * p.w + sx];
                        float kv = weights[k++];
                        r += float((px >> 16) & 0xFFu) * kv;
                        g += float((px >> 8) & 0xFFu) * kv;
                        b += float(px & 0xFFu) * kv;
                    }
                }
                uint a = src[y * p.w + x] & 0xFF000000u;
                uint rr = uint(clamp(r / p.divisor + p.bias, 0.0, 255.0));
                uint gg = uint(clamp(g / p.divisor + p.bias, 0.0, 255.0));
                uint bb = uint(clamp(b / p.divisor + p.bias, 0.0, 255.0));
                dst[y * p.w + x] = a | (rr << 16) | (gg << 8) | bb;
            }
            """
    };

    private VkInstance instance;
    private VkPhysicalDevice physicalDevice;
    private VkDevice device;
    private VkQueue queue;
    private long commandPool;
    private long descriptorLayout;
    private long pipelineLayout;
    private long[] pipelines = new long[SHADERS.length];
    private int memoryType = -1;
    private int maxWorkGroups = 65535;
    private String deviceName = "";
    private boolean ready;
    private boolean initialized;

    public VulkanAccelerator() {
    }

    @Override
    public String name() {
        return "vulkan";
    }

    @Override
    public int priority() {
        // 当前实现每次调用重建资源，重滤波仍慢于 OpenCL；gpu.auto 时让 OpenCL 优先。
        return 90;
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
        // 默认 auto 不自动选 GPU；显式指定或 gpu.auto=true 才启用。
        String mode = System.getProperty("pixforge.accelerator", "auto");
        if (!"vulkan".equalsIgnoreCase(mode) && !Boolean.getBoolean("pixforge.gpu.auto")) {
            return false;
        }
        init();
        return ready;
    }

    @Override
    public int[] grayscale(int[] argb) {
        return run(1, argb);
    }

    @Override
    public int[] invert(int[] argb) {
        return run(0, argb);
    }

    @Override
    public int[] sepia(int[] argb) {
        return run(2, argb);
    }

    public String deviceName() {
        return deviceName;
    }

    private synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkApplicationInfo app = VkApplicationInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_APPLICATION_INFO)
                    .pApplicationName(stack.UTF8("pixforge"))
                    .applicationVersion(VK_MAKE_VERSION(1, 0, 0))
                    .pEngineName(stack.UTF8("pixforge"))
                    .engineVersion(VK_MAKE_VERSION(1, 0, 0))
                    .apiVersion(VK_API_VERSION_1_0);
            VkInstanceCreateInfo ici = VkInstanceCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                    .pApplicationInfo(app);
            PointerBuffer p = stack.mallocPointer(1);
            check(vkCreateInstance(ici, null, p), "vkCreateInstance");
            instance = new VkInstance(p.get(0), ici);

            IntBuffer count = stack.mallocInt(1);
            check(vkEnumeratePhysicalDevices(instance, count, null), "enumerate devices");
            if (count.get(0) == 0) {
                return;
            }
            PointerBuffer devices = stack.mallocPointer(count.get(0));
            check(vkEnumeratePhysicalDevices(instance, count, devices), "enumerate devices");
            int queueFamily = -1;
            for (int i = 0; i < count.get(0); i++) {
                VkPhysicalDevice candidate = new VkPhysicalDevice(devices.get(i), instance);
                int family = computeFamily(candidate, stack);
                if (family < 0) {
                    continue;
                }
                physicalDevice = candidate;
                queueFamily = family;
                break;
            }
            if (physicalDevice == null) {
                return;
            }
            VkPhysicalDeviceProperties deviceProps = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(physicalDevice, deviceProps);
            deviceName = deviceProps.deviceNameString();
            maxWorkGroups = deviceProps.limits().maxComputeWorkGroupCount(0);
            if (deviceProps.limits().maxComputeWorkGroupInvocations() < WORKGROUP) {
                return;
            }
            VkPhysicalDeviceMemoryProperties memProps = VkPhysicalDeviceMemoryProperties.calloc(stack);
            vkGetPhysicalDeviceMemoryProperties(physicalDevice, memProps);
            for (int i = 0; i < memProps.memoryTypeCount(); i++) {
                int flags = memProps.memoryTypes(i).propertyFlags();
                if ((flags & (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT
                        | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT))
                        == (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT
                        | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) {
                    memoryType = i;
                    break;
                }
            }
            if (memoryType < 0) {
                return;
            }

            VkDeviceQueueCreateInfo.Buffer qci = VkDeviceQueueCreateInfo.calloc(1, stack);
            qci.get(0).sType(VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO)
                    .queueFamilyIndex(queueFamily)
                    .pQueuePriorities(stack.floats(1.0f));
            VkDeviceCreateInfo dci = VkDeviceCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO)
                    .pQueueCreateInfos(qci);
            check(vkCreateDevice(physicalDevice, dci, null, p), "vkCreateDevice");
            device = new VkDevice(p.get(0), physicalDevice, dci);
            vkGetDeviceQueue(device, queueFamily, 0, p);
            queue = new VkQueue(p.get(0), device);

            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(3, stack);
            for (int i = 0; i < 3; i++) {
                bindings.get(i).binding(i)
                        .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                        .descriptorCount(1)
                        .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            }
            VkDescriptorSetLayoutCreateInfo dlci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(bindings);
            LongBuffer pl = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device, dlci, null, pl), "descriptor layout");
            descriptorLayout = pl.get(0);

            VkPushConstantRange.Buffer pcRange = VkPushConstantRange.calloc(1, stack);
            pcRange.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).offset(0).size(20);
            VkPipelineLayoutCreateInfo plci = VkPipelineLayoutCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
                    .pSetLayouts(stack.longs(descriptorLayout))
                    .pPushConstantRanges(pcRange);
            check(vkCreatePipelineLayout(device, plci, null, pl), "pipeline layout");
            pipelineLayout = pl.get(0);

            for (int i = 0; i < SHADERS.length; i++) {
                pipelines[i] = createPipeline(stack, SHADERS[i]);
            }

            VkCommandPoolCreateInfo cpci = VkCommandPoolCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO)
                    .queueFamilyIndex(queueFamily)
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);
            check(vkCreateCommandPool(device, cpci, null, pl), "command pool");
            commandPool = pl.get(0);
            ready = true;
            Runtime.getRuntime().addShutdownHook(new Thread(this::release, "pixforge-vulkan-shutdown"));
        } catch (Throwable t) {
            ready = false;
            if (Boolean.getBoolean("pixforge.gpu.debug")) {
                System.err.println("[pixforge-vulkan] unavailable: " + t);
            }
        }
    }

    private int computeFamily(VkPhysicalDevice physical, MemoryStack stack) {
        IntBuffer count = stack.mallocInt(1);
        vkGetPhysicalDeviceQueueFamilyProperties(physical, count, null);
        if (count.get(0) == 0) {
            return -1;
        }
        VkQueueFamilyProperties.Buffer props = VkQueueFamilyProperties.calloc(count.get(0), stack);
        vkGetPhysicalDeviceQueueFamilyProperties(physical, count, props);
        for (int i = 0; i < props.capacity(); i++) {
            if ((props.get(i).queueFlags() & VK_QUEUE_COMPUTE_BIT) != 0) {
                return i;
            }
        }
        return -1;
    }

    private long createPipeline(MemoryStack stack, String source) {
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        long result = shaderc_compile_into_spv(compiler, source,
                Shaderc.shaderc_compute_shader, "kernel.comp", "main", options);
        try {
            if (shaderc_result_get_compilation_status(result)
                    != Shaderc.shaderc_compilation_status_success) {
                throw new IllegalStateException("shader compile: "
                        + shaderc_result_get_error_message(result));
            }
            ByteBuffer spv = shaderc_result_get_bytes(result);
            VkShaderModuleCreateInfo smci = VkShaderModuleCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO)
                    .pCode(spv);
            LongBuffer module = stack.mallocLong(1);
            check(vkCreateShaderModule(device, smci, null, module), "shader module");
            VkPipelineShaderStageCreateInfo stage = VkPipelineShaderStageCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK_SHADER_STAGE_COMPUTE_BIT)
                    .module(module.get(0))
                    .pName(stack.UTF8("main"));
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType(VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO)
                    .layout(pipelineLayout)
                    .stage(stage);
            LongBuffer pipeline = stack.mallocLong(1);
            check(vkCreateComputePipelines(device, VK_NULL_HANDLE, info, null, pipeline),
                    "compute pipeline");
            vkDestroyShaderModule(device, module.get(0), null);
            return pipeline.get(0);
        } finally {
            shaderc_result_release(result);
            shaderc_compile_options_release(options);
            shaderc_compiler_release(compiler);
        }
    }

    private synchronized int[] run(int index, int[] src) {
        if (!ready || src == null || src.length == 0) {
            return null;
        }
        int n = src.length;
        long bytes = (long) n * Integer.BYTES;
        int groups = (n + WORKGROUP - 1) / WORKGROUP;
        if (groups > maxWorkGroups) {
            return null;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long[] input = createBuffer(stack, bytes);
            long[] output = createBuffer(stack, bytes);
            try {
                PointerBuffer mapped = stack.mallocPointer(1);
                vkMapMemory(device, input[1], 0, bytes, 0, mapped);
                MemoryUtil.memByteBuffer(mapped.get(0), (int) bytes).asIntBuffer().put(src);
                vkUnmapMemory(device, input[1]);

                VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
                sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(2);
                VkDescriptorPoolCreateInfo dpci = VkDescriptorPoolCreateInfo.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                        .maxSets(1).pPoolSizes(sizes);
                LongBuffer pool = stack.mallocLong(1);
                check(vkCreateDescriptorPool(device, dpci, null, pool), "descriptor pool");
                try {
                    VkDescriptorSetAllocateInfo dsai = VkDescriptorSetAllocateInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                            .descriptorPool(pool.get(0))
                            .pSetLayouts(stack.longs(descriptorLayout));
                    LongBuffer set = stack.mallocLong(1);
                    check(vkAllocateDescriptorSets(device, dsai, set), "descriptor set");

                    VkDescriptorBufferInfo.Buffer inInfo = VkDescriptorBufferInfo.calloc(1, stack);
                    inInfo.get(0).buffer(input[0]).offset(0).range(bytes);
                    VkDescriptorBufferInfo.Buffer outInfo = VkDescriptorBufferInfo.calloc(1, stack);
                    outInfo.get(0).buffer(output[0]).offset(0).range(bytes);
                    VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(2, stack);
                    writes.get(0).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                            .dstSet(set.get(0)).dstBinding(0).descriptorCount(1)
                            .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                            .pBufferInfo(inInfo);
                    writes.get(1).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                            .dstSet(set.get(0)).dstBinding(1).descriptorCount(1)
                            .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                            .pBufferInfo(outInfo);
                    vkUpdateDescriptorSets(device, writes, null);

                    VkCommandBufferAllocateInfo cbai = VkCommandBufferAllocateInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                            .commandPool(commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                            .commandBufferCount(1);
                    PointerBuffer pcmd = stack.mallocPointer(1);
                    check(vkAllocateCommandBuffers(device, cbai, pcmd), "command buffer");
                    VkCommandBuffer cmd = new VkCommandBuffer(pcmd.get(0), device);
                    VkCommandBufferBeginInfo begin = VkCommandBufferBeginInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                            .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
                    vkBeginCommandBuffer(cmd, begin);
                    vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipelines[index]);
                    vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE,
                            pipelineLayout, 0, set, null);
                    vkCmdDispatch(cmd, groups, 1, 1);
                    VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                    barrier.get(0).sType(VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                            .srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                            .dstAccessMask(VK_ACCESS_HOST_READ_BIT);
                    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                            VK_PIPELINE_STAGE_HOST_BIT, 0, barrier, null, null);
                    vkEndCommandBuffer(cmd);

                    VkSubmitInfo submit = VkSubmitInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_SUBMIT_INFO)
                            .pCommandBuffers(pcmd);
                    check(vkQueueSubmit(queue, submit, VK_NULL_HANDLE), "queue submit");
                    check(vkQueueWaitIdle(queue), "queue wait");

                    vkMapMemory(device, output[1], 0, bytes, 0, mapped);
                    int[] dst = new int[n];
                    MemoryUtil.memByteBuffer(mapped.get(0), (int) bytes).asIntBuffer().get(dst);
                    vkUnmapMemory(device, output[1]);
                    vkFreeCommandBuffers(device, commandPool, pcmd);
                    return dst;
                } finally {
                    vkDestroyDescriptorPool(device, pool.get(0), null);
                }
            } finally {
                destroyBuffer(input);
                destroyBuffer(output);
            }
        } catch (Throwable t) {
            if (Boolean.getBoolean("pixforge.gpu.debug")) {
                System.err.println("[pixforge-vulkan] kernel failed: " + t);
            }
            return null;
        }
    }

    private synchronized java.awt.image.BufferedImage convolveImage(
            java.awt.image.BufferedImage img, float[] kernel, int size,
            double divisor, double bias) {
        if (!ready || size < 1 || size % 2 == 0 || kernel.length != size * size
                || !Double.isFinite(divisor) || divisor == 0 || !Double.isFinite(bias)) {
            return null;
        }
        int w = img.getWidth(), h = img.getHeight();
        int groupsX = (w + 15) / 16, groupsY = (h + 15) / 16;
        if (groupsX > maxWorkGroups || groupsY > maxWorkGroups) {
            return null;
        }
        int[] src = img.getRGB(0, 0, w, h, null, 0, w);
        int[] dst = new int[w * h];
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long[] input = createBuffer(stack, (long) src.length * Integer.BYTES);
            long[] output = createBuffer(stack, (long) dst.length * Integer.BYTES);
            long[] weights = createBuffer(stack, (long) kernel.length * Float.BYTES);
            try {
                PointerBuffer mapped = stack.mallocPointer(1);
                vkMapMemory(device, input[1], 0, (long) src.length * Integer.BYTES, 0, mapped);
                MemoryUtil.memByteBuffer(mapped.get(0), src.length * Integer.BYTES)
                        .asIntBuffer().put(src);
                vkUnmapMemory(device, input[1]);
                vkMapMemory(device, weights[1], 0, (long) kernel.length * Float.BYTES, 0, mapped);
                MemoryUtil.memByteBuffer(mapped.get(0), kernel.length * Float.BYTES)
                        .asFloatBuffer().put(kernel);
                vkUnmapMemory(device, weights[1]);

                VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
                sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(3);
                VkDescriptorPoolCreateInfo dpci = VkDescriptorPoolCreateInfo.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                        .maxSets(1).pPoolSizes(sizes);
                LongBuffer pool = stack.mallocLong(1);
                check(vkCreateDescriptorPool(device, dpci, null, pool), "descriptor pool");
                try {
                    VkDescriptorSetAllocateInfo dsai = VkDescriptorSetAllocateInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                            .descriptorPool(pool.get(0))
                            .pSetLayouts(stack.longs(descriptorLayout));
                    LongBuffer set = stack.mallocLong(1);
                    check(vkAllocateDescriptorSets(device, dsai, set), "descriptor set");

                    long[] handles = {input[0], output[0], weights[0]};
                    VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(3, stack);
                    for (int i = 0; i < 3; i++) {
                        VkDescriptorBufferInfo.Buffer info = VkDescriptorBufferInfo.calloc(1, stack);
                        long range = i == 0 ? (long) src.length * Integer.BYTES
                                : i == 1 ? (long) dst.length * Integer.BYTES
                                : (long) kernel.length * Float.BYTES;
                        info.get(0).buffer(handles[i]).offset(0).range(range);
                        writes.get(i).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                                .dstSet(set.get(0)).dstBinding(i).descriptorCount(1)
                                .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                                .pBufferInfo(info);
                    }
                    vkUpdateDescriptorSets(device, writes, null);

                    VkCommandBufferAllocateInfo cbai = VkCommandBufferAllocateInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                            .commandPool(commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                            .commandBufferCount(1);
                    PointerBuffer pcmd = stack.mallocPointer(1);
                    check(vkAllocateCommandBuffers(device, cbai, pcmd), "command buffer");
                    VkCommandBuffer cmd = new VkCommandBuffer(pcmd.get(0), device);
                    VkCommandBufferBeginInfo begin = VkCommandBufferBeginInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                            .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
                    vkBeginCommandBuffer(cmd, begin);
                    vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipelines[3]);
                    vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE,
                            pipelineLayout, 0, set, null);
                    ByteBuffer pc = stack.malloc(20);
                    pc.putInt(w).putInt(h).putInt(size / 2)
                            .putFloat((float) divisor).putFloat((float) bias).flip();
                    vkCmdPushConstants(cmd, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, pc);
                    vkCmdDispatch(cmd, groupsX, groupsY, 1);
                    VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                    barrier.get(0).sType(VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                            .srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                            .dstAccessMask(VK_ACCESS_HOST_READ_BIT);
                    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                            VK_PIPELINE_STAGE_HOST_BIT, 0, barrier, null, null);
                    vkEndCommandBuffer(cmd);
                    VkSubmitInfo submit = VkSubmitInfo.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_SUBMIT_INFO)
                            .pCommandBuffers(pcmd);
                    check(vkQueueSubmit(queue, submit, VK_NULL_HANDLE), "queue submit");
                    check(vkQueueWaitIdle(queue), "queue wait");
                    vkMapMemory(device, output[1], 0, (long) dst.length * Integer.BYTES, 0, mapped);
                    MemoryUtil.memByteBuffer(mapped.get(0), dst.length * Integer.BYTES)
                            .asIntBuffer().get(dst);
                    vkUnmapMemory(device, output[1]);
                    vkFreeCommandBuffers(device, commandPool, pcmd);
                    java.awt.image.BufferedImage result = new java.awt.image.BufferedImage(
                            w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
                    result.setRGB(0, 0, w, h, dst, 0, w);
                    return result;
                } finally {
                    vkDestroyDescriptorPool(device, pool.get(0), null);
                }
            } finally {
                destroyBuffer(input);
                destroyBuffer(output);
                destroyBuffer(weights);
            }
        } catch (Throwable t) {
            if (Boolean.getBoolean("pixforge.gpu.debug")) {
                System.err.println("[pixforge-vulkan] convolve failed: " + t);
            }
            return null;
        }
    }

    private long[] createBuffer(MemoryStack stack, long size) {
        VkBufferCreateInfo info = VkBufferCreateInfo.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO)
                .size(size)
                .usage(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT)
                .sharingMode(VK_SHARING_MODE_EXCLUSIVE);
        LongBuffer buffer = stack.mallocLong(1);
        check(vkCreateBuffer(device, info, null, buffer), "create buffer");
        VkMemoryRequirements req = VkMemoryRequirements.calloc(stack);
        vkGetBufferMemoryRequirements(device, buffer.get(0), req);
        VkMemoryAllocateInfo alloc = VkMemoryAllocateInfo.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                .allocationSize(req.size())
                .memoryTypeIndex(memoryType);
        LongBuffer memory = stack.mallocLong(1);
        check(vkAllocateMemory(device, alloc, null, memory), "allocate memory");
        check(vkBindBufferMemory(device, buffer.get(0), memory.get(0), 0), "bind memory");
        return new long[]{buffer.get(0), memory.get(0)};
    }

    private void destroyBuffer(long[] buffer) {
        vkDestroyBuffer(device, buffer[0], null);
        vkFreeMemory(device, buffer[1], null);
    }

    private static void check(int result, String operation) {
        if (result != VK_SUCCESS) {
            throw new IllegalStateException(operation + " failed: " + result);
        }
    }

    private synchronized void release() {
        ready = false;
        if (device != null) {
            for (long pipeline : pipelines) {
                if (pipeline != 0) {
                    vkDestroyPipeline(device, pipeline, null);
                }
            }
            if (pipelineLayout != 0) {
                vkDestroyPipelineLayout(device, pipelineLayout, null);
            }
            if (descriptorLayout != 0) {
                vkDestroyDescriptorSetLayout(device, descriptorLayout, null);
            }
            if (commandPool != 0) {
                vkDestroyCommandPool(device, commandPool, null);
            }
            vkDestroyDevice(device, null);
        }
        if (instance != null) {
            vkDestroyInstance(instance, null);
        }
    }
}
