/* Porpoise 5.0: a host test of src/porpoise_vk_smaa.inc (the code the console
 * runs, included as it is) on any Vulkan device, e.g. Mesa's lavapipe:
 *   tests/smaa/test-smaa.sh
 * A shallow black/white edge with hard steps goes through SMAA; the steps must
 * come out blended and the flat areas untouched.
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include <vulkan/vulkan.h>

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

namespace ps5::debug
{
void mark(const char *line) { std::printf("trace: %s\n", line); }
} // namespace ps5::debug

namespace
{
constexpr unsigned max_slots = 3;
struct State
{
    VkPhysicalDevice gpu = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    std::mutex queue_mutex;
    VkCommandPool command_pool = VK_NULL_HANDLE;
};
State s;
#include "porpoise_vk_smaa.inc"
} // namespace

#define OK(x)                                                                                                          \
    do                                                                                                                 \
    {                                                                                                                  \
        if ((x) != VK_SUCCESS)                                                                                         \
        {                                                                                                              \
            std::printf("FAIL: %s\n", #x);                                                                             \
            return 1;                                                                                                  \
        }                                                                                                              \
    } while (0)

int main(int argc, char **argv)
{
    const int mode = argc > 1 ? std::atoi(argv[1]) : 1;
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo ici{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ici.pApplicationInfo = &app;
    VkInstance instance;
    OK(vkCreateInstance(&ici, nullptr, &instance));
    uint32_t count = 1;
    vkEnumeratePhysicalDevices(instance, &count, &s.gpu);
    if (!count)
        return std::printf("FAIL: no device\n"), 1;
    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(s.gpu, &props);
    std::printf("device: %s\n", props.deviceName);
    float prio = 1;
    VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qi.queueCount = 1;
    qi.pQueuePriorities = &prio;
    VkDeviceCreateInfo dci{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qi;
    OK(vkCreateDevice(s.gpu, &dci, nullptr, &s.device));
    vkGetDeviceQueue(s.device, 0, 0, &s.queue);
    VkCommandPoolCreateInfo pci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    OK(vkCreateCommandPool(s.device, &pci, nullptr, &s.command_pool));

    /* The game's picture: a shallow edge, white below y = 20 + x / 5, with hard steps. */
    const unsigned W = 96, H = 64;
    std::vector<uint8_t> src(W * H * 4);
    for (unsigned y = 0; y < H; ++y)
        for (unsigned x = 0; x < W; ++x)
        {
            const uint8_t v = float(y) > 20.0f + float(x) / 5.0f ? 255 : 0;
            uint8_t *p = &src[(y * W + x) * 4];
            p[0] = p[1] = p[2] = v;
            p[3] = 255;
        }
    SmaaImage picture;
    if (!smaa_make_image(picture, VK_FORMAT_R8G8B8A8_UNORM, W, H,
                         VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT))
        return std::printf("FAIL: picture\n"), 1;
    /* A buffer for the upload and the read back. */
    VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bi.size = W * H * 4;
    bi.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    VkBuffer buffer;
    OK(vkCreateBuffer(s.device, &bi, nullptr, &buffer));
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(s.device, buffer, &req);
    VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    ai.allocationSize = req.size;
    ai.memoryTypeIndex = smaa_memory_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
                                                                  VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    VkDeviceMemory memory;
    OK(vkAllocateMemory(s.device, &ai, nullptr, &memory));
    OK(vkBindBufferMemory(s.device, buffer, memory, 0));
    void *mapped;
    OK(vkMapMemory(s.device, memory, 0, VK_WHOLE_SIZE, 0, &mapped));
    std::memcpy(mapped, src.data(), src.size());

    g_smaa.mode = mode;
    VkCommandBufferAllocateInfo ca{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    ca.commandPool = s.command_pool;
    ca.commandBufferCount = 1;
    VkCommandBuffer cmd;
    OK(vkAllocateCommandBuffers(s.device, &ca, &cmd));
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VkFence fence;
    OK(vkCreateFence(s.device, &fi, nullptr, &fence));
    VkImageView result = VK_NULL_HANDLE;
    /* Twice, through two slots, as frames go: the second run takes the
     * images over from the first (the start barrier from READ_ONLY). */
    for (unsigned frame = 0; frame < 2; ++frame)
    {
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        OK(vkBeginCommandBuffer(cmd, &begin));
        VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b.image = picture.image;
        b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        b.oldLayout = frame ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED;
        b.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        b.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0,
                             nullptr, 1, &b);
        VkBufferImageCopy copy{};
        copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.imageExtent = {W, H, 1};
        vkCmdCopyBufferToImage(cmd, buffer, picture.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
        b.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        b.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        b.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        b.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr,
                             0, nullptr, 1, &b);
        result = smaa_apply(cmd, frame, picture.view, W, H);
        if (frame == 1)
        {
            /* The smoothed picture back to the buffer. */
            VkImageMemoryBarrier r{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            r.srcQueueFamilyIndex = r.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            r.image = g_smaa.output.image;
            r.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            r.oldLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            r.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
            r.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
            r.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0,
                                 nullptr, 0, nullptr, 1, &r);
            vkCmdCopyImageToBuffer(cmd, g_smaa.output.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, 1, &copy);
            r.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
            r.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0,
                                 nullptr, 0, nullptr, 1, &r);
        }
        OK(vkEndCommandBuffer(cmd));
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &cmd;
        OK(vkQueueSubmit(s.queue, 1, &submit, fence));
        OK(vkWaitForFences(s.device, 1, &fence, VK_TRUE, UINT64_MAX));
        OK(vkResetFences(s.device, 1, &fence));
    }
    if (result != g_smaa.output.view)
        return std::printf("FAIL: SMAA didn't run (failed=%d)\n", int(g_smaa.failed)), 1;
    const uint8_t *out = static_cast<const uint8_t *>(mapped);
    unsigned blended = 0, flat_changed = 0;
    double change = 0;
    for (unsigned y = 0; y < H; ++y)
        for (unsigned x = 0; x < W; ++x)
        {
            const uint8_t a = src[(y * W + x) * 4], b = out[(y * W + x) * 4];
            const float edge_y = 20.0f + float(x) / 5.0f;
            const bool far = std::fabs(float(y) - edge_y) > 3.0f;
            if (b > 8 && b < 247)
                ++blended;
            if (far && a != b)
                ++flat_changed;
            change += std::fabs(float(a) - float(b));
        }
    std::printf("mode %d: %u pixels blended, %u flat pixels changed, mean change %.2f\n", mode, blended, flat_changed,
                change / (W * H));
    /* A few rows of the edge, for the eye. */
    for (unsigned y = 18; y < 26; ++y)
    {
        for (unsigned x = 0; x < 48; ++x)
            std::printf("%c", " .:-=+*#%@"[out[(y * W + x) * 4] * 9 / 255]);
        std::printf("\n");
    }
    smaa_free_image(picture);
    smaa_release();
    const bool pass = blended >= W / 2 && flat_changed == 0;
    std::printf("%s\n", pass ? "PASS" : "FAIL");
    return pass ? 0 : 1;
}
