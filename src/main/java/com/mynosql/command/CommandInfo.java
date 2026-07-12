package com.mynosql.command;

import java.lang.annotation.*;

/**
 * CommandInfo —— 自定义注解
 *
 * 【什么是注解？】
 * 注解是 Java 的一种元数据，可以加在类、方法、字段上，不会直接影响代码逻辑，
 * 但可以在运行时通过反射读取，用来做配置、文档生成等。
 *
 * 常见内置注解：@Override（重写父类方法）、@Deprecated（标记过时）
 * 这里我们自定义一个注解，标记命令的帮助信息。
 *
 * 【知识点：自定义注解、@Target、@Retention】
 * @Target(ElementType.METHOD) —— 这个注解只能加在方法上
 * @Retention(RetentionPolicy.RUNTIME) —— 运行时可以通过反射读取
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommandInfo {

    /** 命令名称 */
    String name();

    /** 命令的使用说明 */
    String usage();

    /** 命令的详细描述 */
    String description() default "";
}
