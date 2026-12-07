package com.yu;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling
public class PaymentApplication {
    public static void main(String[] args){SpringApplication.run(PaymentApplication.class,args);}
}
