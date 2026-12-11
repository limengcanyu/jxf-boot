package org.asura.basic.aop;

import org.springframework.stereotype.Service;

@Service
public class SampleServiceImpl implements SampleService {

    @Override
    public String compute() {
        return "compute successfully";
    }

    @Override
    public String computeAndFail() {
        throw new IllegalStateException("演示异常：用来触发 AfterThrowing");
    }
}
