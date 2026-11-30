/* Porpoise 5.0: SMAA 1x on the game's picture, before the screen filter.
 * Copyright (C) 2026 Ruben (Project Porpoise), GPL-3.0-or-later. SMAA itself
 * (shaders/smaa/smaa.h, the lookup textures) is Jorge Jimenez et al.'s, MIT.
 *
 * Included in porpoise_vk.cpp's own namespace (it needs State s). Three compute
 * passes at the picture's own size, the way SMAA's reference runs them:
 *   edges    the game's picture -> edges (luma edge detection)
 *   weights  edges + AreaTex + SearchTex -> blending weights
 *   blend    the game's picture + weights -> the smoothed picture
 * smaa_apply() records them and hands back the smoothed picture's view (in
 * SHADER_READ_ONLY_OPTIMAL, as the game's own is), or the game's own view when
 * SMAA is off or anything about it failed. One set of images serves every
 * frame slot: the queue runs the slots' work in order, and each run starts
 * with a barrier after the last one's reads. The descriptor sets are per slot,
 * since a set can't change while a pending command buffer uses it. */

#include "porpoise_smaa_shaders.inc"
#include "porpoise_smaa_textures.inc"

constexpr std::uint32_t AREATEX_WIDTH_PX = 160, AREATEX_HEIGHT_PX = 560; /* RG8 */
constexpr std::uint32_t SEARCHTEX_WIDTH_PX = 64, SEARCHTEX_HEIGHT_PX = 16; /* R8 */
static_assert(sizeof porpoise_smaa_area == AREATEX_WIDTH_PX * AREATEX_HEIGHT_PX * 2, "AreaTex");
static_assert(sizeof porpoise_smaa_search == SEARCHTEX_WIDTH_PX * SEARCHTEX_HEIGHT_PX, "SearchTex");

struct SmaaImage
{
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
};

struct Smaa
{
    int mode = 0;       /* what's asked: 0 off, 1 SMAA, 2 SMAA Ultra (set_smaa) */
    int built_mode = 0; /* the preset the pipelines were made for */
    bool failed = false; /* something couldn't be made on this device: off until it closes */
    VkDescriptorSetLayout layout = VK_NULL_HANDLE;
    VkPipelineLayout pipeline_layout = VK_NULL_HANDLE;
    VkPipeline pipelines[3] = {};
    VkDescriptorPool pool = VK_NULL_HANDLE;
    VkDescriptorSet sets[max_slots][3] = {};
    VkSampler sampler = VK_NULL_HANDLE; /* linear, clamped to the edge */
    SmaaImage area, search;             /* the lookup textures, uploaded once */
    SmaaImage edges, weights, output;   /* at the picture's size */
    unsigned width = 0, height = 0;
    bool first_use = true; /* the size's images are still UNDEFINED */
};
Smaa g_smaa;

std::uint32_t smaa_memory_type(std::uint32_t bits, VkMemoryPropertyFlags want)
{
    VkPhysicalDeviceMemoryProperties props{};
    vkGetPhysicalDeviceMemoryProperties(s.gpu, &props);
    for (std::uint32_t i = 0; i < props.memoryTypeCount; ++i)
        if ((bits & (1u << i)) && (props.memoryTypes[i].propertyFlags & want) == want)
            return i;
    return UINT32_MAX;
}

void smaa_free_image(SmaaImage &img)
{
    if (img.view)
        vkDestroyImageView(s.device, img.view, nullptr);
    if (img.image)
        vkDestroyImage(s.device, img.image, nullptr);
    if (img.memory)
        vkFreeMemory(s.device, img.memory, nullptr);
    img = SmaaImage{};
}

bool smaa_make_image(SmaaImage &img, VkFormat format, unsigned w, unsigned h, VkImageUsageFlags usage)
{
    VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ci.imageType = VK_IMAGE_TYPE_2D;
    ci.format = format;
    ci.extent = {w, h, 1};
    ci.mipLevels = 1;
    ci.arrayLayers = 1;
    ci.samples = VK_SAMPLE_COUNT_1_BIT;
    ci.tiling = VK_IMAGE_TILING_OPTIMAL;
    ci.usage = usage;
    ci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ci.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(s.device, &ci, nullptr, &img.image) != VK_SUCCESS)
        return false;
    VkMemoryRequirements req{};
    vkGetImageMemoryRequirements(s.device, img.image, &req);
    VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    ai.allocationSize = req.size;
    ai.memoryTypeIndex = smaa_memory_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (ai.memoryTypeIndex == UINT32_MAX)
        ai.memoryTypeIndex = smaa_memory_type(req.memoryTypeBits, 0);
    if (ai.memoryTypeIndex == UINT32_MAX || vkAllocateMemory(s.device, &ai, nullptr, &img.memory) != VK_SUCCESS ||
        vkBindImageMemory(s.device, img.image, img.memory, 0) != VK_SUCCESS)
    {
        smaa_free_image(img);
        return false;
    }
    VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    vi.image = img.image;
    vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
    vi.format = format;
    vi.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    if (vkCreateImageView(s.device, &vi, nullptr, &img.view) != VK_SUCCESS)
    {
        smaa_free_image(img);
        return false;
    }
    return true;
}

void smaa_release_pipelines()
{
    for (VkPipeline &p : g_smaa.pipelines)
    {
        if (p)
            vkDestroyPipeline(s.device, p, nullptr);
        p = VK_NULL_HANDLE;
    }
}

/* Everything SMAA made on this device; on a closing device, after its idle wait. */
void smaa_release()
{
    if (!s.device)
    {
        const int mode = g_smaa.mode;
        g_smaa = Smaa{};
        g_smaa.mode = mode;
        return;
    }
    smaa_release_pipelines();
    smaa_free_image(g_smaa.edges);
    smaa_free_image(g_smaa.weights);
    smaa_free_image(g_smaa.output);
    smaa_free_image(g_smaa.area);
    smaa_free_image(g_smaa.search);
    if (g_smaa.pool)
        vkDestroyDescriptorPool(s.device, g_smaa.pool, nullptr);
    if (g_smaa.pipeline_layout)
        vkDestroyPipelineLayout(s.device, g_smaa.pipeline_layout, nullptr);
    if (g_smaa.layout)
        vkDestroyDescriptorSetLayout(s.device, g_smaa.layout, nullptr);
    if (g_smaa.sampler)
        vkDestroySampler(s.device, g_smaa.sampler, nullptr);
    const int mode = g_smaa.mode;
    g_smaa = Smaa{};
    g_smaa.mode = mode;
}

bool smaa_make_pipelines(int mode)
{
    smaa_release_pipelines();
    const bool ultra = mode == 2;
    const std::uint32_t *code[3] = {ultra ? porpoise_smaa_edges_ultra : porpoise_smaa_edges_high,
                                    ultra ? porpoise_smaa_weights_ultra : porpoise_smaa_weights_high,
                                    ultra ? porpoise_smaa_blend_ultra : porpoise_smaa_blend_high};
    const std::size_t bytes[3] = {ultra ? sizeof porpoise_smaa_edges_ultra : sizeof porpoise_smaa_edges_high,
                                  ultra ? sizeof porpoise_smaa_weights_ultra : sizeof porpoise_smaa_weights_high,
                                  ultra ? sizeof porpoise_smaa_blend_ultra : sizeof porpoise_smaa_blend_high};
    for (int i = 0; i < 3; ++i)
    {
        VkShaderModuleCreateInfo sm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        sm.codeSize = bytes[i];
        sm.pCode = code[i];
        VkShaderModule module = VK_NULL_HANDLE;
        if (vkCreateShaderModule(s.device, &sm, nullptr, &module) != VK_SUCCESS)
            return false;
        VkComputePipelineCreateInfo pi{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        pi.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        pi.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        pi.stage.module = module;
        pi.stage.pName = "main";
        pi.layout = g_smaa.pipeline_layout;
        const VkResult r = vkCreateComputePipelines(s.device, VK_NULL_HANDLE, 1, &pi, nullptr, &g_smaa.pipelines[i]);
        vkDestroyShaderModule(s.device, module, nullptr);
        if (r != VK_SUCCESS)
            return false;
    }
    g_smaa.built_mode = mode;
    return true;
}

/* A one-off upload of the two lookup textures, on the queue, waited for. */
bool smaa_upload_lookups()
{
    const VkDeviceSize area_bytes = sizeof porpoise_smaa_area, search_bytes = sizeof porpoise_smaa_search;
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    bool ok = false;
    do
    {
        VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        bi.size = area_bytes + search_bytes;
        bi.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        bi.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (vkCreateBuffer(s.device, &bi, nullptr, &buffer) != VK_SUCCESS)
            break;
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(s.device, buffer, &req);
        VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        ai.allocationSize = req.size;
        ai.memoryTypeIndex = smaa_memory_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
                                                                      VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        if (ai.memoryTypeIndex == UINT32_MAX || vkAllocateMemory(s.device, &ai, nullptr, &memory) != VK_SUCCESS ||
            vkBindBufferMemory(s.device, buffer, memory, 0) != VK_SUCCESS)
            break;
        void *mapped = nullptr;
        if (vkMapMemory(s.device, memory, 0, VK_WHOLE_SIZE, 0, &mapped) != VK_SUCCESS)
            break;
        std::memcpy(mapped, porpoise_smaa_area, area_bytes);
        std::memcpy(static_cast<char *>(mapped) + area_bytes, porpoise_smaa_search, search_bytes);
        vkUnmapMemory(s.device, memory);

        VkCommandBufferAllocateInfo ca{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        ca.commandPool = s.command_pool;
        ca.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ca.commandBufferCount = 1;
        if (vkAllocateCommandBuffers(s.device, &ca, &cmd) != VK_SUCCESS)
        {
            cmd = VK_NULL_HANDLE;
            break;
        }
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        (void)vkBeginCommandBuffer(cmd, &begin);
        VkImageMemoryBarrier b[2] = {{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER}, {VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER}};
        VkImage images[2] = {g_smaa.area.image, g_smaa.search.image};
        for (int i = 0; i < 2; ++i)
        {
            b[i].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            b[i].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            b[i].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            b[i].srcQueueFamilyIndex = b[i].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            b[i].image = images[i];
            b[i].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        }
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0,
                             nullptr, 2, b);
        VkBufferImageCopy copy[2] = {};
        copy[0].bufferOffset = 0;
        copy[0].imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy[0].imageExtent = {AREATEX_WIDTH_PX, AREATEX_HEIGHT_PX, 1};
        copy[1].bufferOffset = area_bytes;
        copy[1].imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy[1].imageExtent = {SEARCHTEX_WIDTH_PX, SEARCHTEX_HEIGHT_PX, 1};
        vkCmdCopyBufferToImage(cmd, buffer, g_smaa.area.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy[0]);
        vkCmdCopyBufferToImage(cmd, buffer, g_smaa.search.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy[1]);
        for (int i = 0; i < 2; ++i)
        {
            b[i].srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            b[i].dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
            b[i].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            b[i].newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        }
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr,
                             0, nullptr, 2, b);
        (void)vkEndCommandBuffer(cmd);
        VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        if (vkCreateFence(s.device, &fi, nullptr, &fence) != VK_SUCCESS)
        {
            fence = VK_NULL_HANDLE;
            break;
        }
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &cmd;
        VkResult r;
        {
            std::lock_guard<std::mutex> lock(s.queue_mutex);
            r = vkQueueSubmit(s.queue, 1, &submit, fence);
        }
        ok = r == VK_SUCCESS && vkWaitForFences(s.device, 1, &fence, VK_TRUE, 2000000000ull) == VK_SUCCESS;
    } while (false);
    if (fence)
        vkDestroyFence(s.device, fence, nullptr);
    if (cmd)
        vkFreeCommandBuffers(s.device, s.command_pool, 1, &cmd);
    if (buffer)
        vkDestroyBuffer(s.device, buffer, nullptr);
    if (memory)
        vkFreeMemory(s.device, memory, nullptr);
    return ok;
}

/* What doesn't depend on the picture's size: once per device. */
bool smaa_start()
{
    VkSamplerCreateInfo si{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    si.magFilter = si.minFilter = VK_FILTER_LINEAR;
    si.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    si.addressModeU = si.addressModeV = si.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    si.maxLod = 0.0f;
    if (vkCreateSampler(s.device, &si, nullptr, &g_smaa.sampler) != VK_SUCCESS)
        return false;
    VkDescriptorSetLayoutBinding bindings[4] = {};
    for (std::uint32_t i = 0; i < 4; ++i)
    {
        bindings[i].binding = i;
        bindings[i].descriptorType =
            i == 3 ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        bindings[i].descriptorCount = 1;
        bindings[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    }
    VkDescriptorSetLayoutCreateInfo li{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
    li.bindingCount = 4;
    li.pBindings = bindings;
    if (vkCreateDescriptorSetLayout(s.device, &li, nullptr, &g_smaa.layout) != VK_SUCCESS)
        return false;
    VkPushConstantRange range{VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(float) * 4};
    VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    pl.setLayoutCount = 1;
    pl.pSetLayouts = &g_smaa.layout;
    pl.pushConstantRangeCount = 1;
    pl.pPushConstantRanges = &range;
    if (vkCreatePipelineLayout(s.device, &pl, nullptr, &g_smaa.pipeline_layout) != VK_SUCCESS)
        return false;
    VkDescriptorPoolSize sizes[2] = {{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, max_slots * 3 * 3},
                                     {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, max_slots * 3}};
    VkDescriptorPoolCreateInfo pi{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    pi.maxSets = max_slots * 3;
    pi.poolSizeCount = 2;
    pi.pPoolSizes = sizes;
    if (vkCreateDescriptorPool(s.device, &pi, nullptr, &g_smaa.pool) != VK_SUCCESS)
        return false;
    VkDescriptorSetLayout layouts[max_slots * 3];
    for (VkDescriptorSetLayout &l : layouts)
        l = g_smaa.layout;
    VkDescriptorSetAllocateInfo ai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    ai.descriptorPool = g_smaa.pool;
    ai.descriptorSetCount = max_slots * 3;
    ai.pSetLayouts = layouts;
    if (vkAllocateDescriptorSets(s.device, &ai, &g_smaa.sets[0][0]) != VK_SUCCESS)
        return false;
    if (!smaa_make_image(g_smaa.area, VK_FORMAT_R8G8_UNORM, AREATEX_WIDTH_PX, AREATEX_HEIGHT_PX,
                         VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT) ||
        !smaa_make_image(g_smaa.search, VK_FORMAT_R8_UNORM, SEARCHTEX_WIDTH_PX, SEARCHTEX_HEIGHT_PX,
                         VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT))
        return false;
    return smaa_upload_lookups();
}

bool smaa_size(unsigned w, unsigned h)
{
    if (g_smaa.width == w && g_smaa.height == h && g_smaa.output.image)
        return true;
    /* The old images may still be read by a frame in flight. */
    {
        std::lock_guard<std::mutex> lock(s.queue_mutex);
        (void)vkDeviceWaitIdle(s.device);
    }
    smaa_free_image(g_smaa.edges);
    smaa_free_image(g_smaa.weights);
    smaa_free_image(g_smaa.output);
    g_smaa.width = g_smaa.height = 0;
    const VkImageUsageFlags usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT;
    if (!smaa_make_image(g_smaa.edges, VK_FORMAT_R8G8B8A8_UNORM, w, h, usage) ||
        !smaa_make_image(g_smaa.weights, VK_FORMAT_R8G8B8A8_UNORM, w, h, usage) ||
        !smaa_make_image(g_smaa.output, VK_FORMAT_R8G8B8A8_UNORM, w, h, usage))
        return false;
    g_smaa.width = w;
    g_smaa.height = h;
    g_smaa.first_use = true;
    char line[96];
    std::snprintf(line, sizeof line, "vk: SMAA images at %ux%u", w, h);
    ps5::debug::mark(line);
    return true;
}

/* Records SMAA on `source` (the game's picture, SHADER_READ_ONLY_OPTIMAL) for
 * frame slot `slot`; the view to sample instead, or `source` as it is. */
VkImageView smaa_apply(VkCommandBuffer cmd, unsigned slot, VkImageView source, unsigned w, unsigned h)
{
    if (g_smaa.mode == 0 || g_smaa.failed || !s.device || !source || w == 0 || h == 0 || slot >= max_slots ||
        w > 8192 || h > 8192)
        return source;
    auto fail = [&](const char *what) {
        g_smaa.failed = true;
        ps5::debug::mark((std::string("vk: SMAA off: ") + what).c_str());
        return source;
    };
    if (!g_smaa.layout && !smaa_start())
        return fail("couldn't set up");
    if (g_smaa.built_mode != g_smaa.mode)
    {
        {
            std::lock_guard<std::mutex> lock(s.queue_mutex);
            (void)vkDeviceWaitIdle(s.device);
        }
        if (!smaa_make_pipelines(g_smaa.mode))
            return fail("no pipelines");
    }
    if (!smaa_size(w, h))
        return fail("no images");

    /* This slot's three sets: what each pass reads and writes. */
    VkImageView reads[3][3] = {{source, VK_NULL_HANDLE, VK_NULL_HANDLE},
                               {g_smaa.edges.view, g_smaa.area.view, g_smaa.search.view},
                               {source, g_smaa.weights.view, VK_NULL_HANDLE}};
    const VkImageView writes[3] = {g_smaa.edges.view, g_smaa.weights.view, g_smaa.output.view};
    VkDescriptorImageInfo infos[3][4] = {};
    VkWriteDescriptorSet wr[12];
    std::uint32_t n = 0;
    for (int pass = 0; pass < 3; ++pass)
    {
        for (std::uint32_t b = 0; b < 4; ++b)
        {
            const VkImageView v = b == 3 ? writes[pass] : reads[pass][b];
            if (!v)
                continue;
            infos[pass][b].sampler = g_smaa.sampler;
            infos[pass][b].imageView = v;
            infos[pass][b].imageLayout = b == 3 ? VK_IMAGE_LAYOUT_GENERAL
                                         : (v == source || v == g_smaa.area.view || v == g_smaa.search.view)
                                             ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
                                             : VK_IMAGE_LAYOUT_GENERAL;
            VkWriteDescriptorSet &w1 = wr[n++];
            w1 = VkWriteDescriptorSet{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
            w1.dstSet = g_smaa.sets[slot][pass];
            w1.dstBinding = b;
            w1.descriptorCount = 1;
            w1.descriptorType = b == 3 ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            w1.pImageInfo = &infos[pass][b];
        }
    }
    vkUpdateDescriptorSets(s.device, n, wr, 0, nullptr);

    auto barrier = [&](VkImage image, VkImageLayout from, VkImageLayout to, VkAccessFlags src, VkAccessFlags dst) {
        VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        b.srcAccessMask = src;
        b.dstAccessMask = dst;
        b.oldLayout = from;
        b.newLayout = to;
        b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b.image = image;
        b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        return b;
    };
    /* After the last frame's reads (the screen's fragment shader, these
     * passes): all three images to GENERAL for writing. */
    const VkImageLayout out_was =
        g_smaa.first_use ? VK_IMAGE_LAYOUT_UNDEFINED : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    const VkImageLayout mid_was = g_smaa.first_use ? VK_IMAGE_LAYOUT_UNDEFINED : VK_IMAGE_LAYOUT_GENERAL;
    VkImageMemoryBarrier start[3] = {
        barrier(g_smaa.edges.image, mid_was, VK_IMAGE_LAYOUT_GENERAL, VK_ACCESS_SHADER_READ_BIT,
                VK_ACCESS_SHADER_WRITE_BIT),
        barrier(g_smaa.weights.image, mid_was, VK_IMAGE_LAYOUT_GENERAL, VK_ACCESS_SHADER_READ_BIT,
                VK_ACCESS_SHADER_WRITE_BIT),
        barrier(g_smaa.output.image, out_was, VK_IMAGE_LAYOUT_GENERAL, VK_ACCESS_SHADER_READ_BIT,
                VK_ACCESS_SHADER_WRITE_BIT)};
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                         VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 0, nullptr, 3, start);
    g_smaa.first_use = false;

    const float metrics[4] = {1.0f / float(w), 1.0f / float(h), float(w), float(h)};
    const std::uint32_t gx = (w + 7) / 8, gy = (h + 7) / 8;
    for (int pass = 0; pass < 3; ++pass)
    {
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, g_smaa.pipelines[pass]);
        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, g_smaa.pipeline_layout, 0, 1,
                                &g_smaa.sets[slot][pass], 0, nullptr);
        vkCmdPushConstants(cmd, g_smaa.pipeline_layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof metrics, metrics);
        vkCmdDispatch(cmd, gx, gy, 1);
        if (pass < 2)
        {
            /* This pass's output, read by the next. */
            VkImageMemoryBarrier b = barrier(pass == 0 ? g_smaa.edges.image : g_smaa.weights.image,
                                             VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL,
                                             VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT);
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0,
                                 nullptr, 0, nullptr, 1, &b);
        }
    }
    /* The smoothed picture, for the screen's (or frame generation's) draw. */
    VkImageMemoryBarrier done =
        barrier(g_smaa.output.image, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT);
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                         VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 0,
                         nullptr, 1, &done);
    return g_smaa.output.view;
}
