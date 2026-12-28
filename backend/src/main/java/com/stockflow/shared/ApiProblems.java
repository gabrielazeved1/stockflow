package com.stockflow.shared;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// 401 e 500 entram sozinhos na documentação, e o 403 sai da lista de perfis
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ApiProblems {

    ProblemType[] value() default {};

    // lista vazia marca a operação como pública
    String[] roles() default {"ADMIN", "MANAGER", "OPERATOR"};
}
