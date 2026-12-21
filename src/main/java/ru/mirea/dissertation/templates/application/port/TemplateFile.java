package ru.mirea.dissertation.templates.application.port;
import java.util.*;
public interface TemplateFile {
    List<String> inspect(byte[] content);
    byte[] fill(byte[] content,Map<String,String> values,List<String> annotations,String versionLabel);
}
