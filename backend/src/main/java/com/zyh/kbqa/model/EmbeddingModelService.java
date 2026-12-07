package com.zyh.kbqa.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.zyh.kbqa.aiclient.AiClient;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingOverride;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.model.EmbeddingModelDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 用户向量（嵌入）模型管理：支持多个配置并指定当前启用项，支持在线发现模型与测试自动探测维度。
 */
@Service
@RequiredArgsConstructor
public class EmbeddingModelService {

    private static final int MAX_MODELS = 20;

    private final UserEmbeddingModelMapper mapper;
    private final SecretCipher cipher;
    private final AiClient aiClient;

    public List<EmbeddingVO> list(Long userId) {
        return mapper.selectList(new LambdaQueryWrapper<UserEmbeddingModel>()
                        .eq(UserEmbeddingModel::getUserId, userId)
                        .orderByAsc(UserEmbeddingModel::getId))
                .stream().map(EmbeddingVO::of).toList();
    }

    public Optional<UserEmbeddingModel> findActive(Long userId) {
        List<UserEmbeddingModel> all = mapper.selectList(new LambdaQueryWrapper<UserEmbeddingModel>()
                .eq(UserEmbeddingModel::getUserId, userId)
                .orderByAsc(UserEmbeddingModel::getId));
        if (all.isEmpty()) {
            return Optional.empty();
        }
        return all.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive())).findFirst()
                .or(() -> Optional.of(all.get(0)));
    }

    public UserEmbeddingModel requireActiveEntity(Long userId) {
        return findActive(userId).orElseThrow(() ->
                BizException.badRequest("请先在「设置 → 模型 → 向量模型」中配置一个向量模型"));
    }

    public EmbeddingOverride resolveActive(Long userId) {
        UserEmbeddingModel m = requireActiveEntity(userId);
        return new EmbeddingOverride(m.getBaseUrl(), decrypt(m), m.getModel(), m.getDimension());
    }

    public EmbeddingVO create(Long userId, EmbeddingReq req) {
        if (!StringUtils.hasText(req.apiKey())) {
            throw BizException.badRequest("请填写 API Key");
        }
        long existing = mapper.selectCount(new LambdaQueryWrapper<UserEmbeddingModel>()
                .eq(UserEmbeddingModel::getUserId, userId));
        if (existing >= MAX_MODELS) {
            throw BizException.badRequest("最多添加 " + MAX_MODELS + " 个向量模型");
        }
        checkNameUnique(userId, req.name().strip(), null);

        String baseUrl = req.baseUrl().strip().replaceAll("/+$", "");
        String model = req.model().strip();
        String key = req.apiKey().strip();
        int dim = resolveDimension(baseUrl, key, model, req.dimension());

        boolean shouldActivate = existing == 0 || Boolean.TRUE.equals(req.active());
        if (shouldActivate) {
            clearActive(userId);
        }

        UserEmbeddingModel m = new UserEmbeddingModel();
        m.setUserId(userId);
        m.setName(req.name().strip());
        m.setBaseUrl(baseUrl);
        m.setModel(model);
        m.setDimension(dim);
        m.setApiKeyEnc(cipher.encrypt(key));
        m.setApiKeyTail(key.length() <= 4 ? key : key.substring(key.length() - 4));
        m.setIsActive(shouldActivate);
        mapper.insert(m);
        return EmbeddingVO.of(mapper.selectById(m.getId()));
    }

    public EmbeddingVO update(Long userId, Long id, EmbeddingReq req) {
        UserEmbeddingModel m = requireOwned(id, userId);
        checkNameUnique(userId, req.name().strip(), id);

        String baseUrl = req.baseUrl().strip().replaceAll("/+$", "");
        String model = req.model().strip();
        String plainKey = StringUtils.hasText(req.apiKey()) ? req.apiKey().strip() : decrypt(m);
        int dim = resolveDimension(baseUrl, plainKey, model, req.dimension());

        m.setName(req.name().strip());
        m.setBaseUrl(baseUrl);
        m.setModel(model);
        m.setDimension(dim);
        if (StringUtils.hasText(req.apiKey())) {
            m.setApiKeyEnc(cipher.encrypt(plainKey));
            m.setApiKeyTail(plainKey.length() <= 4 ? plainKey : plainKey.substring(plainKey.length() - 4));
        }
        if (Boolean.TRUE.equals(req.active())) {
            clearActive(userId);
            m.setIsActive(true);
        }
        m.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(m);
        return EmbeddingVO.of(mapper.selectById(id));
    }

    public EmbeddingVO activate(Long userId, Long id) {
        UserEmbeddingModel m = requireOwned(id, userId);
        clearActive(userId);
        m.setIsActive(true);
        m.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(m);
        return EmbeddingVO.of(m);
    }

    public void delete(Long userId, Long id) {
        UserEmbeddingModel target = requireOwned(id, userId);
        mapper.deleteById(id);
        if (Boolean.TRUE.equals(target.getIsActive())) {
            List<UserEmbeddingModel> rest = mapper.selectList(new LambdaQueryWrapper<UserEmbeddingModel>()
                    .eq(UserEmbeddingModel::getUserId, userId)
                    .orderByAsc(UserEmbeddingModel::getId));
            if (!rest.isEmpty()) {
                UserEmbeddingModel next = rest.get(0);
                next.setIsActive(true);
                mapper.updateById(next);
            }
        }
    }

    public List<String> discover(Long userId, EmbeddingDiscoverReq req) {
        String apiKey = req.apiKey();
        if (!StringUtils.hasText(apiKey)) {
            if (req.id() == null) {
                throw BizException.badRequest("请先填写 API Key");
            }
            apiKey = decrypt(requireOwned(req.id(), userId));
        }
        return aiClient.discoverModels(req.baseUrl().strip().replaceAll("/+$", ""), apiKey.strip(), "embedding");
    }

    public EmbeddingTestResult test(Long userId, EmbeddingTestReq req) {
        String apiKey = req.apiKey();
        if (!StringUtils.hasText(apiKey)) {
            if (req.id() == null) {
                throw BizException.badRequest("请填写 API Key");
            }
            apiKey = decrypt(requireOwned(req.id(), userId));
        }
        Integer dim = req.dimension() != null && req.dimension() > 0 ? req.dimension() : null;
        return aiClient.testEmbedding(new EmbeddingOverride(
                req.baseUrl().strip().replaceAll("/+$", ""), apiKey.strip(), req.model().strip(), dim));
    }

    private int resolveDimension(String baseUrl, String apiKey, String model, Integer requestedDim) {
        if (requestedDim != null && requestedDim > 0) {
            if (requestedDim > 8192) {
                throw BizException.badRequest("向量维度不能超过 8192");
            }
            return requestedDim;
        }
        EmbeddingTestResult probed = aiClient.testEmbedding(new EmbeddingOverride(baseUrl, apiKey, model, null));
        if (probed == null || probed.dimension() == null || probed.dimension() <= 0) {
            throw BizException.badRequest("无法自动探测向量维度，请在高级设置中手动填写维度");
        }
        return probed.dimension();
    }

    private void clearActive(Long userId) {
        mapper.update(new LambdaUpdateWrapper<UserEmbeddingModel>()
                .eq(UserEmbeddingModel::getUserId, userId)
                .set(UserEmbeddingModel::getIsActive, false));
    }

    private String decrypt(UserEmbeddingModel m) {
        try {
            return cipher.decrypt(m.getApiKeyEnc());
        } catch (IllegalArgumentException e) {
            throw BizException.badRequest("向量模型“" + m.getName() + "”的 API Key 无法解密，请在设置中重新填写");
        }
    }

    private void checkNameUnique(Long userId, String name, Long excludeId) {
        boolean exists = mapper.exists(new LambdaQueryWrapper<UserEmbeddingModel>()
                .eq(UserEmbeddingModel::getUserId, userId)
                .eq(UserEmbeddingModel::getName, name)
                .ne(excludeId != null, UserEmbeddingModel::getId, excludeId));
        if (exists) {
            throw BizException.conflict("已有同名的向量模型配置");
        }
    }

    private UserEmbeddingModel requireOwned(Long id, Long userId) {
        UserEmbeddingModel m = mapper.selectById(id);
        if (m == null || !m.getUserId().equals(userId)) {
            throw BizException.notFound("向量模型不存在");
        }
        return m;
    }
}
