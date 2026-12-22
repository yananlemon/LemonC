#pragma once
#include <QtWidgets>
#include <QOpenGLWidget>
using Obj=QJsonObject;
using Arr=QJsonArray;
inline QFont face(int size,bool bold=false, bool mono=false){
    QFont f(mono?"Consolas":"Microsoft YaHei UI");
    f.setPixelSize(size); f.setBold(bold); return f;
}

class GraphSurface final: public QOpenGLWidget {
    QGraphicsView *view;
public:
    explicit GraphSurface(QGraphicsView *v):view(v){}
    void paintGL() override {
        QPainter painter(this);
        painter.setRenderHint(QPainter::Antialiasing);
        view->render(&painter,QRectF(rect()),rect());
    }
};

class Graph : public QGraphicsView {
    QGraphicsScene world;
    struct Node {
        QRectF box;
        Obj data;
        QString title,caption,body;
        bool folded=false;
    };
    QVector<Node> nodes;
    QHash<QString,QGraphicsPathItem*> routes;
    QGraphicsPathItem* highlighted=nullptr;
    QPen normalPen;
    int selected=-1;
    QPoint origin;
    void drawBackground(QPainter* p,const QRectF& r) override {
        p->fillRect(r, Qt::white);
    }
    void drawForeground(QPainter* p,const QRectF& r) override {
        for(int i=0;i<nodes.size();++i){
            auto &n=nodes[i]; auto b=n.box;
            if(!r.intersects(b.adjusted(-4,-4,4,4)))continue;
            bool active=i==selected;
            QColor accent(n.folded?"#AC5F15":"#315786");
            p->setPen(Qt::NoPen); p->setBrush(QColor(25,44,77,24));
            p->drawRoundedRect(b.translated(0,3),4,4);
            QLinearGradient glass(b.topLeft(), b.bottomLeft());
            glass.setColorAt(0, active ? "#6d94c4" : "#f6fbff");
            glass.setColorAt(.52, active ? "#395e91" : "#e5f2ff");
            glass.setColorAt(1, active ? "#203d68" : "#bfd8f2");
            p->setBrush(glass);
            p->setPen(QPen(active?QColor("#edb530"):QColor("#557ca7"),active?3:1.5));
            p->drawRoundedRect(b,4,4);
            p->setPen(active?QColor("#e1edff"):accent);
            p->setFont(face(12,true));
            p->drawText(b.adjusted(14,10,-12,0),Qt::AlignTop,p->fontMetrics().elidedText(n.caption,Qt::ElideRight,b.width()-26));
            p->setPen(QColor(active?"white":"#132f54")); p->setFont(face(16,true,true));
            p->drawText(b.adjusted(14,33,-10,0),Qt::AlignTop,p->fontMetrics().elidedText(n.title,Qt::ElideRight,b.width()-24));
            if(!n.body.isEmpty()){
                p->setFont(face(13,false,true));
                p->drawText(b.adjusted(14,60,-8,-5),Qt::AlignTop,n.body);
            }
        }
    }
    QGraphicsPathItem* edge(int a,int b,QString kind={}){
        auto s=nodes[a].box,t=nodes[b].box;
        QPointF start(s.center().x(),s.bottom()),end(t.center().x(),t.top());
        QPainterPath path(start);
        if(end.y()<=start.y()){
            qreal x=qMax(s.right(),t.right())+24;
            path.lineTo(start+QPointF(0,18));path.lineTo(x,start.y()+18);
            path.lineTo(x,end.y()-20);path.lineTo(end-QPointF(0,20));path.lineTo(end);
        }else{
            qreal dy=(end.y()-start.y())*.5;
            path.lineTo(start + QPointF(0,dy));
            path.lineTo(end - QPointF(0,dy));
            path.lineTo(end);
        }
        QColor c(kind=="true"?"#10876C":kind=="false"?"#C36B32":"#384e6b");
        auto route=world.addPath(path,QPen(c,1.7));
        world.addPolygon(QPolygonF{end,end+QPointF(-5,-8),end+QPointF(5,-8)},Qt::NoPen,c);
        if(!kind.isEmpty()&&kind!="next"){
            auto tag=world.addSimpleText(kind,face(12,true));
            tag->setBrush(c);tag->setPos(path.pointAtPercent(.43)+QPointF(5,-10));
        }
        return route;
    }
    int tree(Obj o,int depth,int& leaf){
        int idx=nodes.size();
        Arr kids=o["children"].toArray();
        bool fold=o["folded"].toBool();
        QString cap=o["kind"].toString().section('.',-1)+"   ·   L"+QString::number(o["startLine"].toInt());
        if(fold)cap="已折叠   "+cap;
        else if(depth==0&&!kids.isEmpty())cap+=QString("   +%1").arg(kids.size());
                auto snippet=[this](Obj item){
            int line=item["startLine"].toInt(),col=item["startColumn"].toInt();
            if(line<1||line>source.size()||col<1)return QString();
            auto text=source[line-1].mid(col-1);
            if(item["endLine"].toInt()==line)text=text.left(item["endColumn"].toInt()-col);
            return text.trimmed();
        };
        QString title=o["label"].toString(),role=o["edgeLabel"].toString();
        if(role=="condition")cap="条件    /    "+cap;
        if(role=="thenStmt")cap="成立    /    "+cap;
        if(role=="elseStmt")cap="否则    /    "+cap;
        if(!fold && o["kind"]!="Group"){
            auto part=snippet(o);
            if(o["kind"].toString().endsWith(".Block")&&kids.size()==1)part=snippet(kids.first().toObject());
            if(!part.isEmpty()&&part!="{"&&part.size()<=55)title=part;
        }
        if(!kids.empty())cap="▸  "+cap;
        static const QHash<QString,QString> roles{{"init","初始化"},{"condition","条件"},{"update","更新"},{"body","循环体"}};
        if(roles.contains(role))cap=roles.value(role)+"  "+cap;
        nodes.append(Node{{},o,title,cap,{},fold});
        QList<int> sub;
        if(depth>0)for(QJsonValue v:kids)sub<<tree(v.toObject(),depth-1,leaf);
        double x=sub.empty()?leaf++*250.0:(nodes[sub.first()].box.x()+nodes[sub.last()].box.x())/2;
        nodes[idx].box=QRectF(x,-depth*120,232,70);
        for(int j:sub)edge(idx,j);
        return idx;
    }
    void mousePressEvent(QMouseEvent* e) override {origin=e->pos();QGraphicsView::mousePressEvent(e);}
    void mouseReleaseEvent(QMouseEvent* e) override {
        QGraphicsView::mouseReleaseEvent(e);
        if((e->pos()-origin).manhattanLength()>4)return;
        for(int i=0;i<nodes.size();i++)if(nodes[i].box.contains(mapToScene(e->pos()))){
            selected=i;viewport()->update();pick(nodes[i].data,!nodes[i].data["children"].toArray().empty() && mapToScene(e->pos()).x()<nodes[i].box.left()+30);return;
        }
    }
    void mouseDoubleClickEvent(QMouseEvent* e) override {
        for(auto n:nodes)if(n.box.contains(mapToScene(e->pos()))){
            pick(n.data,true);return;
        }
    }
    void wheelEvent(QWheelEvent* e) override {zoom(e->angleDelta().y()>0?1.15:1/1.15);}
    void resizeEvent(QResizeEvent* e) override {QGraphicsView::resizeEvent(e);fit();}
public:
    QStringList source; std::function<void(Obj,bool)> pick;
    Graph(bool gl){
        setScene(&world);
        if(gl){auto port=new GraphSurface(this);port->setUpdateBehavior(QOpenGLWidget::PartialUpdate);setViewport(port);}
        setViewportUpdateMode(FullViewportUpdate);
        setRenderHint(QPainter::Antialiasing);
        setDragMode(ScrollHandDrag);setTransformationAnchor(AnchorUnderMouse);
        setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
        setVerticalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
        setFrameShape(QFrame::NoFrame);
    }
    void focusRoute(const QString& key){
        if(highlighted)highlighted->setPen(normalPen);
        highlighted=routes.value(key);
        if(highlighted){
            normalPen=highlighted->pen();highlighted->setPen(QPen(QColor("#dc890b"),4));
            ensureVisible(highlighted);
        }
    }
    void focusNode(Obj o){
        for(int i=0;i<nodes.size();++i)if(nodes[i].data["id"]==o["id"] && nodes[i].data["kind"]==o["kind"]){
            selected=i;ensureVisible(nodes[i].box);viewport()->update();return;
        }
    }
    void focusLine(int line){
        for(int i=0;i<nodes.size();++i)for(QJsonValue op:nodes[i].data["instructions"].toArray())
            if(op["startLine"].toInt()==line){selected=i;ensureVisible(nodes[i].box);viewport()->update();return;}
    }
    void zoom(double f){double z=transform().m11();scale(qBound(.12,z*f,2.5)/z,qBound(.12,z*f,2.5)/z);}
    void fit(bool readable=true){
        if(nodes.isEmpty())return;
        QRectF box=world.itemsBoundingRect();
        for(auto& n:nodes)box|=n.box;
        world.setSceneRect(box.adjusted(-1800,-1800,1800,1800));
        resetTransform();fitInView(box.adjusted(-30,-35,30,35),Qt::KeepAspectRatio);
        double z=transform().m11();
        if(z>1.2)scale(1.2/z,1.2/z);
        if(!readable)return;
        if(z<.88)scale(.88/z,.88/z);
        z=transform().m11();
        centerOn(nodes.first().box.center().x(),box.top()+(viewport()->height()/2.-30)/z);
    }
    void showGraph(Obj root,bool cfg){
        highlighted=nullptr;routes.clear();world.clear();nodes.clear();selected=0;
        if(!cfg){
            auto kids=root["children"].toArray();int count=0,leaf=0;
            for(QJsonValue c:kids)count+=qMax(1,int(c["children"].toArray().size()));
            Arr grouped, declarations;
            auto flush=[&]{
                if(declarations.size()>1){
                    Obj group=declarations.first().toObject();
                    group["kind"]="Group";group["label"]=QString("变量声明（%1）").arg(declarations.size());
                    group["children"]=declarations;group["endLine"]=declarations.last()["endLine"];
                    group["endColumn"]=declarations.last()["endColumn"];grouped.append(group);
                }else if(!declarations.empty())grouped.append(declarations.first());
                declarations=Arr{};
            };
            for(QJsonValue k:kids){
                if(root["kind"]!="Group" && k["kind"].toString().endsWith(".VarDecl"))declarations.append(k);
                else{flush();grouped.append(k);}
            }
            flush();root["children"]=grouped;
            tree(root,count>5?1:2,leaf);
        }else{
            auto counts=root["counts"].toObject();
            QHash<QString,int> ids;int y=0;
            for(QJsonValue v:root["blocks"].toArray()){
                Obj o=v.toObject();QString key=o["label"].toString(); ids[key]=nodes.size();
                QStringList lines;auto code=o["instructions"].toArray();
                for(QJsonValue op:code)lines<<op["text"].toString();
                if(!code.empty())o["startLine"]=code.first().toObject()["startLine"];
                int h=72+lines.size()*18;
                nodes.append(Node{QRectF(0,y,430,h),o,key,QString("B%1    ·    L%2").arg(nodes.size()).arg(o["startLine"].toInt())+(root.contains("counts")?QString("    ·    进入 %1 次").arg(counts[key].toInt()):QString()),lines.join('\n')});
                y+=h+72;
            }
            for(QJsonValue e:root["edges"].toArray()){
                int a=ids.value(e["from"].toString(),-1),b=ids.value(e["to"].toString(),-1);
                if(a<0||b<0)continue;
                auto key=e["from"].toString()+" → "+e["to"].toString();
                if(b==a+1)routes[key]=edge(a,b,e["kind"].toString());
                else{
                    bool back=b<=a;auto s=nodes[a].box,t=nodes[b].box;
                    double x=back?-32-16*(a%8):462+16*(a%8);
                    QPointF p(back?0:430,s.center().y()+10),q(back?0:430,t.center().y()-10);
                    QPainterPath route(p);route.lineTo(x,p.y());route.lineTo(x,q.y());route.lineTo(q);
                    QColor c(e["kind"]=="false"?"#BF692D":"#208275");
                    routes[key]=world.addPath(route,QPen(c,1.6));
                    double d=back?-8:8;
                    world.addPolygon(QPolygonF{q,q+QPointF(d,-4),q+QPointF(d,4)},Qt::NoPen,c);
                    auto tag=world.addSimpleText(e["kind"].toString(),face(12,true));
                    tag->setPos(x+3,p.y()-18);tag->setBrush(c);
                }
                if(root.contains("counts")){
                    auto path=routes.value(key);
                    int hits=counts[key].toInt();
                    auto color=hits?QColor("#087d68"):QColor("#aab6c4");
                    path->setPen(QPen(color,hits?2.5:1.2,hits?Qt::SolidLine:Qt::DashLine));
                    auto count=world.addSimpleText(QString("×%1").arg(hits),face(12,true));
                    count->setBrush(color);
                    count->setPos(path->path().pointAtPercent(.55)+QPointF(6,2));
                }
            }
        }
        fit();viewport()->update();
    }
};


