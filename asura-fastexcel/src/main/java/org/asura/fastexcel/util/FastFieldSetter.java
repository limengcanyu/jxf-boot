package org.asura.fastexcel.util;


import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按字段名反射赋值的工具。
 *
 * <p>Excel 解析时"哪个属性接哪一列"是 VO 自己声明的（{@code fieldNameToIndexName}），
 * 不能在编译期写成 setter 调用，所以只能走反射。这里把 {@link Field} 按"类 + 字段名"缓存起来
 * 并提前 {@code setAccessible(true)}，避免每格都重新查找一次。
 *
 * <p>已删除 {@code main()} 里的 100 万次赋值基准和内部 {@code Parent/Child} 测试类：
 * 那是开发期的性能对比实验，没有任何代码引用，留在主代码里只会让人以为它是 API 的一部分。
 */
public class FastFieldSetter {

    // 字段缓存：key=类名+字段名，value=对应的Field对象（已取消访问检查）
    private static final ConcurrentHashMap<String, Field> FIELD_CACHE = new ConcurrentHashMap<>();

    // 类的所有字段缓存：key=Class，value=该类所有字段（含父类）的名称集合
    private static final ConcurrentHashMap<Class<?>, Set<String>> CLASS_FIELDS_CACHE = new ConcurrentHashMap<>();

    /**
     * 初始化类的字段缓存（递归查找父类）
     * @param clazz 目标类
     */
    private static void initClassFields(Class<?> clazz) {
        // 调用方传进来的一定是 target.getClass()，不会是 null；Object 没有可写字段，直接收工
        if (clazz == Object.class) {
            return;
        }
        // 避免重复初始化
        if (CLASS_FIELDS_CACHE.containsKey(clazz)) {
            return;
        }

        Set<String> fieldNames = new HashSet<>();
        // 获取当前类的所有声明字段
        Field[] declaredFields = clazz.getDeclaredFields();
        for (Field field : declaredFields) {
            String key = getFieldCacheKey(clazz, field.getName());
            // 取消访问检查（核心优化点）
            field.setAccessible(true);
            FIELD_CACHE.put(key, field);
            fieldNames.add(field.getName());
        }

        // 递归处理父类，再把父类的字段名并进来
        Class<?> superClass = clazz.getSuperclass();
        // 走到这里 clazz 一定不是 Object（上面已 return），所以 getSuperclass() 不会给 null
        if (superClass != Object.class) {
            initClassFields(superClass);
            // 上一行刚初始化过，缓存里必然有值
            fieldNames.addAll(CLASS_FIELDS_CACHE.get(superClass));
        }

        CLASS_FIELDS_CACHE.put(clazz, fieldNames);
    }

    /**
     * 获取字段缓存的key
     */
    private static String getFieldCacheKey(Class<?> clazz, String fieldName) {
        return clazz.getName() + "#" + fieldName;
    }

    /**
     * 查找字段（优先从缓存获取，支持父类）
     */
    private static Field getField(Class<?> clazz, String fieldName) throws NoSuchFieldException {
        // 初始化缓存
        initClassFields(clazz);

        // 先查当前类
        String key = getFieldCacheKey(clazz, fieldName);
        Field field = FIELD_CACHE.get(key);
        if (field != null) {
            return field;
        }

        // 递归查父类
        Class<?> superClass = clazz.getSuperclass();
        if (superClass != null && superClass != Object.class) {
            return getField(superClass, fieldName);
        }

        throw new NoSuchFieldException("字段不存在：" + clazz.getName() + "." + fieldName);
    }

    /**
     * 给单个对象设置单个字段值
     * @param target 目标对象
     * @param fieldName 字段名
     * @param value 字段值
     */
    public static void setFieldValue(Object target, String fieldName, Object value) {
        if (target == null || fieldName == null) {
            throw new IllegalArgumentException("目标对象或字段名不能为空");
        }
        Class<?> clazz = target.getClass();
        try {
            Field field = getField(clazz, fieldName);
            write(target, field, value);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException("字段不存在：" + fieldName, e);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("字段赋值失败：" + fieldName, e);
        }
    }

    /**
     * 把 Excel 单元格的文本转成字段声明的类型再写进去。
     *
     * <p>Excel 里取出来的每一格都是字符串，而 VO 里的 {@code serialNumber}/{@code level}/
     * {@code usageQuantity} 是数字。直接 {@code field.set} 会抛
     * {@code Can not set java.lang.Integer field ... to java.lang.String}，
     * 所以先按字段类型转换一次；已经是目标类型或目标类型不认识的，原值交给反射自己判定。
     */
    private static void write(Object target, Field field, Object value) throws IllegalAccessException {
        Object converted = coerce(field, value);
        if (converted == null && field.getType().isPrimitive()) {
            // 基本类型不收 null，保留默认值 0
            return;
        }
        field.set(target, converted);
    }

    private static Object coerce(Field field, Object value) {
        Class<?> type = field.getType();
        if (value == null) {
            return null;
        }
        if (type == String.class) {
            return value.toString();
        }
        if (type.isInstance(value)) {
            return value;
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        if (type == Long.class || type == long.class) {
            return toLong(field, text);
        }
        if (type == Integer.class || type == int.class) {
            return toInteger(field, text);
        }
        if (type == Double.class || type == double.class) {
            return parseDecimal(field, text).doubleValue();
        }
        if (type == Boolean.class || type == boolean.class) {
            return Boolean.parseBoolean(text);
        }
        if (type == BigDecimal.class) {
            return parseDecimal(field, text);
        }
        return value;
    }

    /**
     * Excel 里的数字格被人存成文本时会带小数点（{@code "1.0"}）或千分位（{@code "1,000"}），
     * 直接 {@code Long.parseLong} 会抛 {@code NumberFormatException}——那是个 RuntimeException，
     * 一路冒到兜底处理器变成 500「服务器内部错误」，用户既不知道是哪一格错了，也不知道该改什么。
     * 这里统一按 {@link BigDecimal} 解析：整数值（含 1.0）可以收，真带小数（1.5）明确拒绝、不静默截断。
     */
    private static Long toLong(Field field, String text) {
        try {
            return parseDecimal(field, text).longValueExact();
        } catch (ArithmeticException e) {
            throw notIntegral(field, text);
        }
    }

    private static Integer toInteger(Field field, String text) {
        try {
            return parseDecimal(field, text).intValueExact();
        } catch (ArithmeticException e) {
            throw notIntegral(field, text);
        }
    }

    private static BigDecimal parseDecimal(Field field, String text) {
        // 中文逗号也去掉：从中文 Excel 复制出来的数字常带"1，000"
        String cleaned = text.replace(",", "").replace("，", "");
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "字段 " + field.getName() + " 的值 [" + text + "] 不是合法的数字", e);
        }
    }

    private static IllegalArgumentException notIntegral(Field field, String text) {
        return new IllegalArgumentException(
                "字段 " + field.getName() + " 的值 [" + text + "] 不是整数或超出范围（小数不能填进整数列）");
    }

    /**
     * 获取单个对象单个字段值
     * @param target 目标对象
     * @param fieldName 字段名
     * @return 字段值
     */
    public static Object getFieldValue(Object target, String fieldName) {
        if (target == null || fieldName == null) {
            throw new IllegalArgumentException("目标对象或字段名不能为空");
        }
        Class<?> clazz = target.getClass();
        try {
            Field field = getField(clazz, fieldName);

            return readField(field, target);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException("字段不存在：" + fieldName, e);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("字段读取失败：" + fieldName, e);
        }
    }

    /**
     * 读字段值。
     *
     * <p>抽成接缝是为了能测 {@code IllegalAccessException} 那条兜底：{@link #getField} 里已经
     * {@code setAccessible(true)}，正常 JDK 不会走到 catch；但不包起来这个检查异常就得往外抛，
     * 调用方拿到的会是 {@code IllegalAccessException} 而不是这一层统一的 {@code RuntimeException}。</p>
     */
    static Object readField(Field field, Object target) throws IllegalAccessException {
        return field.get(target);
    }

    /**
     * 批量设置对象字段值
     * @param target 目标对象
     * @param fieldValues 字段名-值映射
     */
    public static void batchSetFieldValues(Object target, Map<String, Object> fieldValues) {
        if (target == null || fieldValues == null || fieldValues.isEmpty()) {
            return;
        }
        Class<?> clazz = target.getClass();
        // 不用在这里先 initClassFields：下面每个字段都走 getField()，它自己会初始化缓存。
        // （早先这里多调一次，PIT 把它删掉后行为完全不变——没有测试能杀掉，属于纯冗余。）

        for (Map.Entry<String, Object> entry : fieldValues.entrySet()) {
            String fieldName = entry.getKey();
            Object value = entry.getValue();
            try {
                write(target, getField(clazz, fieldName), value);
            } catch (Exception e) {
                throw new RuntimeException("批量赋值失败，字段：" + fieldName, e);
            }
        }
    }

    /**
     * 清空指定类的字段缓存（用于类加载器刷新场景）
     */
    public static void clearCache(Class<?> clazz) {
        if (clazz == null) {
            return;
        }
        // 移除类的字段名缓存
        CLASS_FIELDS_CACHE.remove(clazz);
        // 移除该类所有字段的缓存
        String className = clazz.getName();
        FIELD_CACHE.keySet().removeIf(key -> key.startsWith(className + "#"));
        // 递归清空父类缓存
        clearCache(clazz.getSuperclass());
    }

    /**
     * 清空所有缓存
     */
    public static void clearAllCache() {
        FIELD_CACHE.clear();
        CLASS_FIELDS_CACHE.clear();
    }
}
