#pragma once
#include <QtWidgets>

// Each node refers to an instruction in the current function and compilation variant.
class IrDiagram : public QGraphicsView {
    QGraphicsScene sceneData;
    struct Card { QString caption,text; int id; };
    void card(int x,int y,Card data,QColor bg,QColor ink){
        auto box=sceneData.addRect(x,y,210,56,QPen(ink,1),bg);
        box->setData(0,data.id);
        if(data.id>=0)box->setCursor(Qt::PointingHandCursor);
        box->setToolTip(data.text.toHtmlEscaped());
        for(int line=0;line<2;++line){
            QFont font(line?"Consolas":"Microsoft YaHei UI");
            font.setPixelSize(line?14:12);font.setBold(!line);
            auto label=new QGraphicsSimpleTextItem(box);label->setFont(font);
            label->setText(QFontMetrics(font).elidedText(line?data.text:data.caption,Qt::ElideRight,190));
            label->setBrush(ink);label->setPos(x+10,y+(line?28:5));
        }
    }
    void arrow(QPointF from,QPointF to){
        QPainterPath curve(from);
        curve.cubicTo(from+QPointF(32,0),to-QPointF(32,0),to);
        QColor c("#7794b2");
        sceneData.addPath(curve,QPen(c,1.7));
        sceneData.addPolygon(QPolygonF{to,to+QPointF(-8,-4),to+QPointF(-8,4)},Qt::NoPen,c);
    }
    void mousePressEvent(QMouseEvent* e) override{
        auto item=itemAt(e->pos());
        if(item && e->button()==Qt::LeftButton){
            while(item->parentItem())item=item->parentItem();
            auto id=item->data(0);
            if(id.isValid() && id.toInt()>=0 && jump){jump(id.toInt());return;}
        }
        QGraphicsView::mousePressEvent(e);
    }
    void resizeEvent(QResizeEvent* e) override{
        QGraphicsView::resizeEvent(e);fit();
    }
    void fit(){
        resetTransform();
        double factor=qBound(.65,viewport()->width()/778.,1.18);
        scale(factor,factor);
    }
public:
    std::function<void(int)> jump;
    IrDiagram(){
        setScene(&sceneData);setRenderHint(QPainter::Antialiasing);
        setBackgroundBrush(QColor("#f5f8fc"));setDragMode(ScrollHandDrag);
        setMinimumHeight(120);
    }
    void clearDiagram(){sceneData.clear();}
    void renderRow(const QList<QJsonObject>& code,int row,const QList<int>& users){
        sceneData.clear();
        auto current=code.at(row);
        QList<Card> sources,sinks;
        auto describe=[&](int id,QString label){
            auto op=code.at(id);
            return Card{QString("%1   #%2   L%3").arg(label).arg(id).arg(op["startLine"].toInt()),op["text"].toString(),id};
        };
        for(QJsonValue arg:current["operands"].toArray()){
            auto defs=arg["definitions"].toArray();
            auto name=arg["value"].toString();
            if(defs.isEmpty())sources.append({arg["kind"]=="VREG"?"未定位定义":"常量 · "+arg["type"].toString(),name,-1});
            for(QJsonValue def:defs){
                int id=def.toInt();
                if(id<0)sources.append({"函数参数",name,-1});
                else sources.append(describe(id,defs.size()>1?"可能来源":"输入"));
            }
        }
        for(int id:users)sinks.append(describe(id,"使用者"));
        if(sources.empty())sources.append({"无显式操作数","—",-1});
        if(sinks.empty())sinks.append({"无后续寄存器使用","—",-1});
        int mid=34*qMax(sources.size()-1,sinks.size()-1);
        for(int side=0;side<2;++side){
            const auto& cards=side?sinks:sources;
            for(int i=0;i<cards.size();++i){
                int y=mid+68*i-34*(cards.size()-1);
                if(side)arrow({590.,double(mid+28)},{640.,double(y+28)});
                else arrow({330.,double(y+28)},{380.,double(mid+28)});
                card(side?640:120,y,cards[i],side?"#dff6ee":"#e5effd",side?"#096c55":"#1b518c");
            }
        }
        card(380,mid,describe(row,"当前指令"),"#fff1d6","#974b0d");
        setSceneRect(sceneData.itemsBoundingRect().adjusted(-12,-9,12,9));
        fit();centerOn(485,mid+28);
    }
};

class IrPanel : public QWidget {
    QComboBox *function=new QComboBox,*variant=new QComboBox;
    QLabel *metrics=new QLabel,*summary=new QLabel;
    QTableWidget *table=new QTableWidget;
    IrDiagram *diagram=new IrDiagram;
    QPlainTextEdit *before=new QPlainTextEdit,*after=new QPlainTextEdit;
    QTabWidget *lower=new QTabWidget;
    QJsonArray programs[2];
    QList<QJsonObject> code;
    QHash<int,QList<int>> consumers;
    int sourceLine=0;
    bool optimized=true;
    static QList<QJsonObject> flatten(QJsonObject fn){
        QList<QJsonObject> rows;
        for(QJsonValue block:fn["blocks"].toArray())
            for(QJsonValue inst:block["instructions"].toArray()){
                auto op=inst.toObject();op["block"]=block["label"];
                rows<<op;
            }
        return rows;
    }
    static QString explanation(QString op){
        static const QMap<QString,QString> hints={
            {"MOV","将右侧值写入目标寄存器"},{"ADD","两项相加"},{"MUL","两项相乘"},
            {"SUB","左操作数减去右操作数"},{"DIV","左操作数除以右操作数"},{"MOD","计算余数"},
            {"BR_TRUE","条件为真时跳转"},{"BR_FALSE","条件为假时跳转"},{"JMP","无条件跳转到目标块"},
            {"RET","从当前函数返回"},{"CALL","按参数顺序调用函数"},{"ARR_SET","写入数组元素"},
            {"ARR_GET","读取数组元素"},{"NEW_ARR","分配数组"},{"PRINT","输出操作数"},
            {"MATRIX_INDEX","检查行列边界并计算偏移"},{"STR_CAT","拼接字符串"},{"EXIT","结束程序"}
        };
        return hints.value(op,op);
    }
    void compareLine(int line){
        int f=function->currentIndex();
        for(int k=0;k<2;++k){
            QStringList rows;
            for(auto inst:flatten(programs[k].at(f).toObject()))
                if(inst["startLine"].toInt()==line)
                    rows<<QString("#%1   %2").arg(inst["id"].toInt()).arg(inst["text"].toString());
            (k?after:before)->setPlainText(rows.isEmpty()?"该行没有对应指令":rows.join('\n'));
        }
    }
    void choose(int row,bool notify){
        if(row<0 || row>=code.size())return;
        QSignalBlocker lock(table);
        table->selectRow(row);
        table->scrollToItem(table->item(row,0),QAbstractItemView::EnsureVisible);
        auto op=code[row];sourceLine=op["startLine"].toInt();
        summary->setText(QString("L%1   ·   %2   ·   %3   |   %4").arg(sourceLine).arg(op["block"].toString(),
            explanation(op["opcode"].toString()),op["text"].toString()));
        summary->setToolTip(summary->text());
        diagram->renderRow(code,row,consumers.value(row));
        compareLine(sourceLine);
        if(notify && selected)selected(op);
    }
    void rebuild(int line,int column){
        int f=function->currentIndex();
        if(f<0)return;
        QSignalBlocker lock(table);
        int k=variant->currentIndex();
        auto fn=programs[k].at(f).toObject();
        code=flatten(fn);
        int other=flatten(programs[1-k].at(f).toObject()).size();
        metrics->setText(QString("指令 %1 → %2    ·    当前 %3 个虚拟寄存器")
            .arg(k?other:code.size()).arg(k?code.size():other).arg(fn["vregCount"].toInt()));
        consumers.clear();table->clearContents();table->setRowCount(code.size());
        int best=-1,score=-1;
        for(int n=0;n<code.size();++n){
            auto op=code.at(n);int l=op["startLine"].toInt();
            QStringList cells{QString::number(n),QString("L%1").arg(l),op["block"].toString(),op["opcode"].toString(),op["text"].toString()};
            for(int col=0;col<cells.size();++col){
                auto item=new QTableWidgetItem(cells[col]);item->setToolTip(cells[col]);
                if(line>0 && l==line)item->setBackground(QColor("#fff1d6"));
                table->setItem(n,col,item);
            }
            if(l==line && line>0){
                int priority=(op["opcode"]=="JMP"?0:1);
                if(column>=op["startColumn"].toInt() && column<op["endColumn"].toInt())priority+=2;
                if(priority>score){best=n;score=priority;}
            }
            for(QJsonValue arg:op["operands"].toArray())
                for(QJsonValue d:arg["definitions"].toArray()){
                    int id=d.toInt();if(id>=0 && (consumers[id].isEmpty() || consumers[id].last()!=n))consumers[id].append(n);
                }
        }
        if(!line && !code.empty())best=0;
        if(best>=0)choose(best,false);
        else{
            table->clearSelection();diagram->clearDiagram();sourceLine=line;compareLine(line);
            summary->setText(QString("L%1 在当前版本中没有对应指令，可切换优化版本查看").arg(line));
        }
    }
public:
    std::function<void(QJsonObject)> selected;
    IrPanel(){
        auto layout=new QVBoxLayout(this);layout->setContentsMargins(6,6,6,6);
        auto bar=new QHBoxLayout;layout->addLayout(bar);
        function->setMinimumWidth(118);variant->addItems({"优化前","优化后"});
        auto caption=new QLabel("函数");
        for(auto label:{caption,metrics,summary}) label->setStyleSheet("QLabel { color: #ffffff; background: #294567; padding: 2px 4px; }");
        bar->addWidget(caption);bar->addWidget(function);bar->addWidget(variant);bar->addStretch();bar->addWidget(metrics);
        auto split=new QSplitter(Qt::Vertical);layout->addWidget(split,1);
        table->setColumnCount(5);table->setHorizontalHeaderLabels({"#","源码","基本块","操作码","LemonIR 指令"});
        table->verticalHeader()->hide();table->setSelectionBehavior(QAbstractItemView::SelectRows);
        table->setEditTriggers(QAbstractItemView::NoEditTriggers);table->setSelectionMode(QAbstractItemView::SingleSelection);
        table->setShowGrid(false);table->setAlternatingRowColors(true);table->horizontalHeader()->setStretchLastSection(true);
        table->setColumnWidth(0,46);table->setColumnWidth(1,62);table->setColumnWidth(2,160);table->setColumnWidth(3,124);
        table->verticalHeader()->setDefaultSectionSize(25);split->addWidget(table);
        auto panel=new QWidget;auto box=new QVBoxLayout(panel);box->setContentsMargins(0,4,0,0);
        summary->setTextFormat(Qt::PlainText);summary->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Preferred);
        summary->setTextInteractionFlags(Qt::TextSelectableByMouse);
        box->addWidget(summary);box->addWidget(lower,1);split->addWidget(panel);
        lower->addTab(diagram,"寄存器依赖 · 点击节点跳转");
        auto compare=new QSplitter;
        for(auto view:{before,after}){
            auto pane=new QWidget;auto col=new QVBoxLayout(pane);col->setContentsMargins(6,5,6,5);
            col->addWidget(new QLabel(view==before?"优化前 · 原始 AST":"优化后 · 折叠 AST"));
            view->setReadOnly(true);view->setLineWrapMode(QPlainTextEdit::NoWrap);col->addWidget(view);compare->addWidget(pane);
        }
        lower->addTab(compare,"本行优化对比");
        split->setSizes({290,260});
        connect(function,&QComboBox::currentIndexChanged,this,[this]{rebuild(0,0);choose(0,true);});
        connect(variant,&QComboBox::currentIndexChanged,this,[this]{rebuild(sourceLine,0);});
        connect(table,&QTableWidget::currentCellChanged,this,[this](int n,int,int,int){choose(n,true);});
        diagram->jump=[this](int n){choose(n,true);};
    }
    void loadProgram(QJsonObject result){
        optimized=result["optimizeEnabled"].toBool();
        programs[optimized]=result["irFunctions"].toArray();
        programs[!optimized]=result["alternateIr"].toArray();
        QSignalBlocker a(function),b(variant);
        function->clear();
        for(QJsonValue fn:programs[0])function->addItem(fn["name"].toString());
        variant->setItemText(0,optimized?"优化前":"优化前 · 本次运行");
        variant->setItemText(1,optimized?"优化后 · 本次运行":"优化后");
        variant->setCurrentIndex(optimized?1:0);
    }
    void locate(int method,int line,int col){
        QSignalBlocker guard(function);
        function->setCurrentIndex(qMax(0,method));rebuild(line,col);
    }
    bool verifyMerge(){
        int row=table->currentRow();
        if(row<0 || code.at(row)["opcode"]!="ADD")return false;
        auto defs=code.at(row)["operands"].toArray().at(0)["definitions"].toArray();
        if(defs.size()!=2)return false;
        diagram->jump(defs.first().toInt());
        bool ok=sourceLine==6 || sourceLine==8;
        diagram->jump(row);return ok && sourceLine==10;
    }
    bool verifyFold(){
        lower->setCurrentIndex(1);
        variant->setCurrentIndex(0);
        bool ok=before->toPlainText().contains("ADD_INT 2, 3") && after->toPlainText().contains("MOV_INT 20");
        variant->setCurrentIndex(1);return ok && sourceLine==3;
    }
};
