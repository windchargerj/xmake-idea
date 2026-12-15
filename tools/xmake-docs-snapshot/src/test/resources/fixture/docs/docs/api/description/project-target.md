## set_kind

### Set target kind

#### Function Prototype

```lua
set_kind(kind: <string>)
```

#### Parameter Description

| Parameter | Description |
|---|---|
| kind | Target type string |

| Value | Description |
| :---: | --- |
| `phony` | Phony target |
| `binary` | Binary target |
| `static` | Static library |

## add_files

### Add source files

#### Function Prototype

```lua
add_files(files: <string|array>, ..., {defines = <string|array>, public|interface|private = <boolean>, force = {$flags}, $flags, ...})
```

#### Parameter Description

| Parameter | Description |
|---|---|
| files | File patterns |
| defines | Preprocessor macros |
| public\|interface\|private | Visibility setting |
| force | Forced compiler flags |

## on_load

### Run custom load script

#### Function Prototype

```lua
on_load(script: <function (target)>)
```

#### Parameter Description

| Parameter | Description |
|---|---|
| script | Load callback |

## on_config

### Run custom config script

#### Function Prototype

```lua
on_config(script: <function (target)>)
```

#### Parameter Description

| Parameter | Description |
|---|---|
| script | Config callback |

## on_build_file

### Run custom build file script

#### Function Prototype

```lua
on_build_file(pattern: <string>, script: <function (target, sourcefile)>)
```

#### Parameter Description

| Parameter | Description |
|---|---|
| pattern | Source pattern |
| script | Build callback |

## set_targetdir

### Set target output directory

#### Function Prototype

```lua
set_targetdir()
```

## target_end

### End target definition
