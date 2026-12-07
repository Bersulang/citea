package com.zyh.kbqa.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zyh.kbqa.aiclient.AiClient;
import com.zyh.kbqa.aiclient.AiDtos.LlmOverride;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.model.ModelDtos.DiscoverReq;
import com.zyh.kbqa.model.ModelDtos.ModelReq;
import com.zyh.kbqa.model.ModelDtos.ModelVO;
import com.zyh.kbqa.model.ModelDtos.TestReq;
import com.zyh.kbqa.model.ModelDtos.TestResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户对话模型配置：一个已保存的 API Key 可启用多个模型，支持在线拉取模型列表、连接测试及提问解析。
 */
@Service
@RequiredArgsConstructor
public class ModelService {

    private static final int MAX_MODELS = 20;
    private static final int MAX_ENABLED_MODELS = 50;
    private static final Set<String> THINKING_MODES = Set.of("auto", "none", "toggle", "levels", "always");

    private final UserModelMapper mapper;
    private final SecretCipher cipher;
    private final AiClient aiClient;
    private final JsonMapper json;

    public List<ModelVO> list(Long userId) {
        return mapper.selectList(new LambdaQueryWrapper<UserModel>()
                        .eq(UserModel::getUserId, userId)
                        .orderByAsc(UserModel::getId))
                .stream().map(this::toVO).toList();
    }

    public ModelVO create(Long userId, ModelReq req) {
        if (!StringUtils.hasText(req.apiKey())) {
            throw BizException.badRequest("请填写 API Key");
        }
        if (mapper.selectCount(new LambdaQueryWrapper<UserModel>().eq(UserModel::getUserId, userId)) >= MAX_MODELS) {
            throw BizException.badRequest("最多添加 " + MAX_MODELS + " 个模型配置");
        }
        checkNameUnique(userId, req.name().strip(), null);
        UserModel m = new UserModel();
        m.setUserId(userId);
        apply(m, req);
        mapper.insert(m);
        return toVO(mapper.selectById(m.getId()));
    }

    public ModelVO update(Long userId, Long id, ModelReq req) {
        UserModel m = requireOwned(id, userId);
        checkNameUnique(userId, req.name().strip(), id);
        apply(m, req);
        m.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(m);
        return toVO(mapper.selectById(id));
    }

    public void delete(Long userId, Long id) {
        mapper.deleteById(requireOwned(id, userId).getId());
    }

    /** 拉取服务商接口下当前 API Key 可用的对话模型列表。 */
    public List<String> discover(Long userId, DiscoverReq req) {
        String apiKey = req.apiKey();
        if (!StringUtils.hasText(apiKey)) {
            if (req.id() == null) {
                throw BizException.badRequest("请先填写 API Key");
            }
            apiKey = decrypt(requireOwned(req.id(), userId));
        }
        return aiClient.discoverModels(req.baseUrl().strip().replaceAll("/+$", ""), apiKey.strip(), "chat");
    }

    /** 用填写的参数发一条简短的消息，确认地址、Key 和模型名称可用。 */
    public TestResult test(Long userId, TestReq req) {
        String apiKey = req.apiKey();
        if (!StringUtils.hasText(apiKey)) {
            if (req.id() == null) {
                throw BizException.badRequest("请填写 API Key");
            }
            apiKey = decrypt(requireOwned(req.id(), userId));
        }
        LlmOverride llm = new LlmOverride(req.baseUrl().strip(), apiKey.strip(), req.model().strip(),
                parseExtraBody(req.extraBody()));
        return aiClient.testLlm(llm);
    }

    /** 提问时使用：根据 modelId 与 modelName 解析模型；modelId 为空时自动取用户第一个已保存的对话模型。 */
    public LlmOverride resolve(Long userId, Long modelId, String modelName) {
        UserModel m;
        if (modelId == null) {
            List<UserModel> all = mapper.selectList(new LambdaQueryWrapper<UserModel>()
                    .eq(UserModel::getUserId, userId)
                    .orderByAsc(UserModel::getId));
            if (all.isEmpty()) {
                throw BizException.badRequest("请先在「设置 → 模型 → 对话模型」中配置一个对话模型");
            }
            m = all.get(0);
        } else {
            m = mapper.selectById(modelId);
            if (m == null || !m.getUserId().equals(userId)) {
                throw BizException.badRequest("所选模型配置不存在，请重新选择");
            }
        }
        String effectiveModel = StringUtils.hasText(modelName) ? modelName.strip() : m.getModel();
        if (effectiveModel.length() > 100) {
            throw BizException.badRequest("模型名称过长");
        }
        return new LlmOverride(m.getBaseUrl(), decrypt(m), effectiveModel, parseExtraBody(m.getExtraBody()));
    }

    private void apply(UserModel m, ModelReq req) {
        List<String> enabled = normalizeModels(req.models(), req.model());
        if (enabled.isEmpty()) {
            throw BizException.badRequest("请至少启用或输入一个模型");
        }
        m.setName(req.name().strip());
        m.setBaseUrl(req.baseUrl().strip().replaceAll("/+$", ""));
        m.setModel(enabled.get(0));
        m.setEnabledModels(json.writeValueAsString(enabled));
        String extra = StringUtils.hasText(req.extraBody()) ? req.extraBody().strip() : null;
        parseExtraBody(extra);
        m.setExtraBody(extra);
        String tm = StringUtils.hasText(req.thinkingMode()) ? req.thinkingMode().strip() : "auto";
        if (!THINKING_MODES.contains(tm)) {
            throw BizException.badRequest("思考模式只能是 auto、none、toggle 或 levels");
        }
        m.setThinkingMode(tm);
        if (StringUtils.hasText(req.apiKey())) {
            String key = req.apiKey().strip();
            m.setApiKeyEnc(cipher.encrypt(key));
            m.setApiKeyTail(key.length() <= 4 ? key : key.substring(key.length() - 4));
        }
    }

    private List<String> normalizeModels(List<String> models, String fallbackSingle) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (models != null) {
            for (String s : models) {
                if (!StringUtils.hasText(s)) continue;
                String clean = s.strip();
                if (clean.length() > 100) {
                    throw BizException.badRequest("模型名称不能超过 100 个字符");
                }
                set.add(clean);
            }
        }
        if (set.isEmpty() && StringUtils.hasText(fallbackSingle)) {
            set.add(fallbackSingle.strip());
        }
        if (set.size() > MAX_ENABLED_MODELS) {
            throw BizException.badRequest("单个配置最多启用 " + MAX_ENABLED_MODELS + " 个模型");
        }
        return new ArrayList<>(set);
    }

    private ModelVO toVO(UserModel m) {
        return ModelVO.of(m, parseEnabledModels(m));
    }

    private List<String> parseEnabledModels(UserModel m) {
        if (!StringUtils.hasText(m.getEnabledModels())) {
            return List.of(m.getModel());
        }
        try {
            JsonNode node = json.readTree(m.getEnabledModels());
            if (!node.isArray() || node.isEmpty()) {
                return List.of(m.getModel());
            }
            List<String> out = new ArrayList<>();
            for (JsonNode item : node) {
                if (item.isString() && StringUtils.hasText(item.asString())) {
                    out.add(item.asString().strip());
                }
            }
            return out.isEmpty() ? List.of(m.getModel()) : out;
        } catch (RuntimeException ignored) {
            return List.of(m.getModel());
        }
    }

    private String decrypt(UserModel m) {
        try {
            return cipher.decrypt(m.getApiKeyEnc());
        } catch (IllegalArgumentException e) {
            throw BizException.badRequest("“" + m.getName() + "”的 API Key 无法解密，请在设置中重新填写");
        }
    }

    /** 附加参数必须是 JSON 对象，例如 {"thinking": {"type": "disabled"}}。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseExtraBody(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            JsonNode node = json.readTree(text);
            if (!node.isObject()) {
                throw BizException.badRequest("附加参数必须是 JSON 对象，例如 {\"thinking\": {\"type\": \"disabled\"}}");
            }
            return json.treeToValue(node, Map.class);
        } catch (BizException e) {
            throw e;
        } catch (RuntimeException e) {
            throw BizException.badRequest("附加参数不是合法的 JSON");
        }
    }

    private void checkNameUnique(Long userId, String name, Long excludeId) {
        boolean exists = mapper.exists(new LambdaQueryWrapper<UserModel>()
                .eq(UserModel::getUserId, userId)
                .eq(UserModel::getName, name)
                .ne(excludeId != null, UserModel::getId, excludeId));
        if (exists) {
            throw BizException.conflict("已有同名的模型配置");
        }
    }

    private UserModel requireOwned(Long id, Long userId) {
        UserModel m = mapper.selectById(id);
        if (m == null || !m.getUserId().equals(userId)) {
            throw BizException.notFound("模型配置不存在");
        }
        return m;
    }
}
