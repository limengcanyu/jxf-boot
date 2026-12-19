package org.asura.modulith.structure;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.DependencyDepth;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模块边界。
 * <p>
 * 纯单元测试：Spring Modulith 在字节码层面分析依赖，不需要启动上下文，也不会碰数据库。
 * 这里除了 {@code verify()} 还断言了具体的依赖方向——只 verify 的话，
 * 把 inventory 改成直接依赖 order 也照样"通过"，因为那只是方向问题，不是违规问题。
 */
class ModulithArchitectureTest {

    private static final ApplicationModules MODULES =
            ApplicationModules.of(AsuraModulithStructureApplication.class);

    @Test
    void boundariesAreValid() {
        MODULES.verify();
    }

    @Test
    void discoversExactlyFourModules() {
        List<String> names = MODULES.stream()
                .map(module -> module.getBasePackage().getName())
                .map(name -> name.substring(name.lastIndexOf('.') + 1))
                .sorted()
                .toList();

        assertThat(names).containsExactly("inventory", "order", "shared", "user");
    }

    @Test
    void sharedIsAnOpenModule() {
        ApplicationModule shared = MODULES.getModuleByName("shared").orElseThrow();

        assertThat(shared.isOpen())
                .as("shared 只放事件与异常，必须是 OPEN 才能被各模块自由引用")
                .isTrue();
    }

    @Test
    void orderDependsOnUserButNotOnInventory() {
        ApplicationModule order = MODULES.getModuleByName("order").orElseThrow();

        assertThat(order.getDependencies(MODULES, DependencyDepth.ALL).containsModuleNamed("user"))
                .as("下单要校验用户存在，应当能依赖 user")
                .isTrue();
        assertThat(order.getDependencies(MODULES, DependencyDepth.ALL).containsModuleNamed("inventory"))
                .as("订单不能知道库存模块的存在，两者只通过 shared 里的事件通信")
                .isFalse();
    }

    @Test
    void inventoryDoesNotDependOnOrder() {
        ApplicationModule inventory = MODULES.getModuleByName("inventory").orElseThrow();

        assertThat(inventory.getDependencies(MODULES, DependencyDepth.ALL).containsModuleNamed("order"))
                .as("库存模块只监听事件，直连订单会让两者形成模块环")
                .isFalse();
    }
}
