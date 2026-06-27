\# TempMine



TempMine é um plugin de minas temporárias



Com ele, os jogadores podem receber tokens e usar esses tokens para criar minas temporárias dentro do servidor.



A versão do plugin é 1.21



\## Como compilar



Para compilar o projeto, é necessário ter o Java e o Maven instalados.



Dentro da pasta do projeto:



```

mvn clean package

```



Depois da compilação, o arquivo `.jar` será gerado na pasta:



```

target/

```



Coloque o arquivo `.jar` gerado dentro na `plugins` do seu servidor e reinicie o servidor



\## Configuração



As opções principais do plugin podem ser alteradas no arquivo:



```

plugins/TempMine/config.yml

```



Após editar a configuração, reinicie o servidor para aplicar as mudanças ou use "/tempmine reload".



